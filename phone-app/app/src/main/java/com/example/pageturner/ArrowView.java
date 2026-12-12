package com.example.pageturner;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

/**
 * A single large chevron that scales with its container (one screen half).
 * Drawn with a thick, round-capped stroke in dim gray to keep OLED power low,
 * while being big and unmistakable in both portrait and landscape.
 */
public class ArrowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean pointsLeft = false;

    public ArrowView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setColor(Color.parseColor("#4A4A4A"));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    /** true = left arrow ‹, false = right arrow ›. */
    public void setLeft(boolean left) {
        if (pointsLeft != left) {
            pointsLeft = left;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }

        // Size relative to the smaller side so each arrow fills its half nicely
        // regardless of orientation.
        float arm = Math.min(w, h) * 0.34f;      // half-height of the chevron
        float halfSpan = arm * 0.42f;            // horizontal reach of the chevron
        paint.setStrokeWidth(arm * 0.26f);

        float cx = w / 2f;
        float cy = h / 2f;
        path.reset();
        if (pointsLeft) {
            path.moveTo(cx + halfSpan, cy - arm);
            path.lineTo(cx - halfSpan, cy);
            path.lineTo(cx + halfSpan, cy + arm);
        } else {
            path.moveTo(cx - halfSpan, cy - arm);
            path.lineTo(cx + halfSpan, cy);
            path.lineTo(cx - halfSpan, cy + arm);
        }
        canvas.drawPath(path, paint);
    }
}
