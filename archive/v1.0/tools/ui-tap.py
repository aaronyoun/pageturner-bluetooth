#!/usr/bin/env python3
"""在手机上按文本或 resource-id 查找并点击控件。

用法: ui-tap.py <文本或 resource-id 片段> [--list]
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

import os
ADB = [os.path.join(os.path.dirname(os.path.abspath(__file__)), "adb.sh")]


def sh(*args, timeout=30):
    return subprocess.run(list(ADB) + list(args), capture_output=True,
                          text=True, timeout=timeout)


def dump():
    sh("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    out = sh("shell", "cat", "/sdcard/ui.xml").stdout
    m = re.search(r"<\?xml.*</hierarchy>", out, re.S)
    return ET.fromstring(m.group(0)) if m else None


def nodes(root):
    return root.iter("node")


def center(bounds):
    nums = [int(x) for x in re.findall(r"\d+", bounds)]
    if len(nums) < 4:
        return None
    return (nums[0] + nums[2]) // 2, (nums[1] + nums[3]) // 2


def main():
    target = sys.argv[1]
    root = dump()
    if root is None:
        print("无法获取界面层级")
        sys.exit(2)
    hits = []
    for n in nodes(root):
        text = n.get("text", "")
        rid = n.get("resource-id", "")
        desc = n.get("content-desc", "")
        if target in text or target in rid or target in desc:
            hits.append((text or rid or desc, n.get("bounds"), n.get("clickable")))
    if "--list" in sys.argv:
        for h in hits:
            print(h)
        sys.exit(0)
    if not hits:
        print("未找到控件: " + target)
        for n in nodes(root):
            t = n.get("text", "")
            if t:
                print("  可见文本:", t, n.get("bounds"))
        sys.exit(1)
    # 优先点击可点击的节点，否则点击其最近的可点击父节点
    pick = next((h for h in hits if h[2] == "true"), hits[0])
    pt = center(pick[1])
    if pt is None:
        print("无法解析坐标:", pick)
        sys.exit(1)
    sh("shell", "input", "tap", str(pt[0]), str(pt[1]))
    print(f"已点击: {pick[0]} @ {pick[1]} -> ({pt[0]},{pt[1]})")
    time.sleep(1.2)


if __name__ == "__main__":
    main()
