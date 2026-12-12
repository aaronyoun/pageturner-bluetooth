#!/usr/bin/env bash
# 手动构建 debug APK —— 绕开 AGP。
#
# 背景：本机环境屏蔽了 utime/utimes 系统调用，JDK 的 Files.copy(COPY_ATTRIBUTES)
# 必然抛 EPERM，而 AGP 的 packageDebugResources 任务正好走这条路径（必然失败）。
# 本脚本用等价的手动流水线：javac -> d8 -> aapt2 -> zip -> zipalign -> apksigner。
#
# 依赖来源：build-manual-deps/（由 ./gradlew :app:exportRuntimeClasspath 导出）
# 产物：$OUT/app-debug.apk
set -euo pipefail

SDK="${ANDROID_HOME:-$HOME/toolchain/android-sdk}"
JDK="${JAVA_HOME:-$HOME/toolchain/jdk-17.0.2}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
PROJ="$(cd "$(dirname "$0")/../phone-app" && pwd)"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEPS_SRC="$ROOT/build-manual-deps"
OUT="${OUT_DIR:-/tmp/pt-build/manual}"

# d8 / aapt2 等脚本需要 java 在 PATH 中
export PATH="$JDK/bin:$PATH"

echo "==> 0/7 准备目录"
python3 - "$OUT" <<'PY'
import os, shutil, sys
out = sys.argv[1]
if os.path.isdir(out):
    shutil.rmtree(out, ignore_errors=True)
for d in ('classes', 'dex', 'gen', 'deps'):
    os.makedirs(os.path.join(out, d), exist_ok=True)
PY

echo "==> 1/7 提取依赖类（去重合并）"
python3 - "$DEPS_SRC" "$OUT/deps" <<'PY'
import glob, io, os, shutil, sys, zipfile
src, dest = sys.argv[1], sys.argv[2]
os.makedirs(dest, exist_ok=True)
count = 0
for path in sorted(glob.glob(os.path.join(src, '*'))):
    if not path.endswith(('.aar', '.jar')):
        continue
    try:
        zf = zipfile.ZipFile(path)
        inner = None
        if path.endswith('.aar'):
            if 'classes.jar' not in zf.namelist():
                zf.close(); continue
            inner = zipfile.ZipFile(io.BytesIO(zf.read('classes.jar')))
            names = inner.namelist()
        else:
            inner = zf
            names = inner.namelist()
        for n in names:
            if not n.endswith('.class'):
                continue
            tgt = os.path.join(dest, n)
            os.makedirs(os.path.dirname(tgt), exist_ok=True)
            if os.path.exists(tgt):
                continue
            with inner.open(n) as f, open(tgt, 'wb') as o:
                shutil.copyfileobj(f, o)
            count += 1
        if inner is not zf:
            inner.close()
        zf.close()
    except Exception as e:
        print('  skip', os.path.basename(path), type(e).__name__)
print(f'  依赖类: {count}')
PY

echo "==> 2/7 aapt2 编译并链接资源（先生成 R.java）"
"$BT/aapt2" compile --dir "$PROJ/app/src/main/res" -o "$OUT/res.zip"
python3 - "$PROJ/app/src/main/AndroidManifest.xml" "$OUT/AndroidManifest.xml" "$PROJ/app/build.gradle" <<'PY2'
import re, sys
src, dst, gradle = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(src, encoding='utf-8').read()
# AGP 会自动注入 package 与 version；手动构建时需要自己补上（不修改源文件）
if 'package=' not in text.split('\n')[1]:
    text = text.replace('<manifest ', '<manifest package="com.example.pageturner" ', 1)
g = open(gradle, encoding='utf-8').read()
vc = re.search(r'versionCode\s+(\d+)', g)
vn = re.search(r'versionName\s+[\'"]([^\'"]+)[\'"]', g)
if vc and 'android:versionCode' not in text:
    text = text.replace('<manifest ', '<manifest android:versionCode="%s" ' % vc.group(1), 1)
if vn and 'android:versionName' not in text:
    text = text.replace('<manifest ', '<manifest android:versionName="%s" ' % vn.group(1), 1)
open(dst, 'w', encoding='utf-8').write(text)
print('  manifest version: code=%s name=%s' % (vc.group(1) if vc else '?', vn.group(1) if vn else '?'))
PY2
"$BT/aapt2" link -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 26 --target-sdk-version 34 \
  --java "$OUT/gen" \
  -o "$OUT/base.apk" "$OUT/res.zip"
echo "  base.apk: $(du -h "$OUT/base.apk" | cut -f1)"

echo "==> 3/7 javac 编译 app（含生成的 R.java）；v2.0 零第三方依赖，不编译 lib/注解库"
find "$PROJ/app/src/main/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
"$JDK/bin/javac" --release 8 -nowarn -encoding UTF-8 \
  -classpath "$ANDROID_JAR:$OUT/deps" \
  -d "$OUT/classes" @"$OUT/sources.txt"
echo "  class 数量: $(find "$OUT/classes" -name '*.class' | wc -l)"

echo "==> 4/7 d8 生成 classes.dex（仅 dex 自研 class，不打包 kotlin/annotation 运行时类）"
find "$OUT/classes" "$OUT/deps" -name 'module-info.class' -delete
python3 - "$BT/d8" "$ANDROID_JAR" "$OUT/dex" "$OUT/classes" <<'PY3'
import os, subprocess, sys
d8, android_jar, out_dir, *roots = sys.argv[1:]
files = []
for root in roots:
    for dirpath, _, names in os.walk(root):
        for n in names:
            if n.endswith('.class'):
                files.append(os.path.join(dirpath, n))
print('  待 dex 的 class:', len(files))
cmd = [d8, '--lib', android_jar, '--min-api', '26', '--output', out_dir] + files
res = subprocess.run(cmd, capture_output=True, text=True)
if res.returncode != 0:
    print(res.stdout[-3000:])
    print(res.stderr[-3000:])
    sys.exit(res.returncode)
PY3
ls -lh "$OUT/dex/classes.dex"


echo "==> 5/7 合并 classes.dex"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -X -0 "$OUT/unsigned.apk" classes.dex >/dev/null)

echo "==> 6/7 zipalign"
"$BT/zipalign" -p -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "==> 7/7 签名"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
mkdir -p "$(dirname "$KS")"
if [ ! -f "$KS" ]; then
  "$JDK/bin/keytool" -genkeypair -v -keystore "$KS" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out "$OUT/app-debug.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT/app-debug.apk" | head -2
echo
echo "APK 就绪: $OUT/app-debug.apk ($(du -h "$OUT/app-debug.apk" | cut -f1))"
