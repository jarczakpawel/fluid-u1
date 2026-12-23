package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

final class Slider extends View {
    interface Listener {
        void moved(int percent);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private final float unit;
    private final Listener listener;
    private int percent;

    Slider(Context context, int percent, Listener listener) {
        super(context);
        this.percent = percent;
        this.listener = listener;
        unit = getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float radius = 13 * unit, middle = getHeight() / 2f, room = getWidth() - 2 * radius;
        float at = radius + room * percent / 100f;
        bar.set(radius - 3 * unit, middle - 3 * unit, getWidth() - radius + 3 * unit, middle + 3 * unit);
        paint.setColor(Panel.CARD);
        canvas.drawRoundRect(bar, 3 * unit, 3 * unit, paint);
        bar.right = at;
        paint.setColor(Panel.ACCENT);
        canvas.drawRoundRect(bar, 3 * unit, 3 * unit, paint);
        canvas.drawCircle(at, middle, radius, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        float radius = 13 * unit;
        int value = Math.round((event.getX() - radius) * 100 / Math.max(1, getWidth() - 2 * radius));
        value = Math.max(1, Math.min(100, value));
        if (value != percent) {
            percent = value;
            listener.moved(value);
            invalidate();
        }
        return true;
    }
}
