package io.github.jarczakpawel.fluidu1;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Welcome extends LinearLayout {
    private final TextView text, settings, note, allow;

    Welcome(final MainActivity activity) {
        super(activity);
        float scale = getResources().getDisplayMetrics().density;
        int space = (int) (24 * scale);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackgroundColor(Color.rgb(20, 25, 29));
        setPadding(space, space, space, space);
        TextView title = label(28, Color.WHITE);
        title.setText(R.string.app_name);
        text = label(18, Color.rgb(170, 182, 190));
        text.setPadding(0, space / 2, 0, space);
        settings = button(space);
        settings.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.settings();
            }
        });
        note = label(15, Color.rgb(170, 182, 190));
        note.setPadding(0, space, 0, space / 2);
        allow = button(space);
        allow.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.askSettings();
            }
        });
        addView(title);
        addView(text);
        addView(settings, new LayoutParams(-2, -2));
        addView(note);
        addView(allow, new LayoutParams(-2, -2));
        translate();
    }

    @SuppressWarnings("deprecation")
    private TextView button(int space) {
        TextView view = label(18, Color.rgb(242, 245, 247));
        view.setPadding(space, space / 2, space, space / 2);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.rgb(38, 48, 55));
        shape.setCornerRadius(space * 10 / 24f);
        view.setBackgroundDrawable(shape);
        return view;
    }

    void translate() {
        Words.turn(this);
        settings.setText(Words.text(getContext(), R.string.settings));
        note.setText(Words.text(getContext(), R.string.allow_note));
        allow.setText(Words.text(getContext(), R.string.allow));
    }

    private TextView label(int size, int color) {
        TextView view = new TextView(getContext());
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    void show(boolean on, int state, boolean printerReady, boolean allowed) {
        setVisibility(on ? View.VISIBLE : View.GONE);
        note.setVisibility(allowed ? View.GONE : View.VISIBLE);
        allow.setVisibility(allowed ? View.GONE : View.VISIBLE);
        text.setText(Words.text(getContext(), state == Link.OFFLINE ? R.string.plug_in
                : printerReady ? R.string.connecting : R.string.printer_starting));
    }
}
