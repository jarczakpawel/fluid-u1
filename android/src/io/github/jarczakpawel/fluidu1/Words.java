package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.view.View;

import java.util.Locale;

final class Words {
    static final String[] CODES = {
            "en", "zh-CN", "zh-TW", "ru", "de", "he", "fr", "tr", "es", "pl", "it", "pt-BR", "nl", "cs", "uk",
            "pt-PT", "sv", "da", "nb", "fi", "sk", "hu", "el", "id", "vi", "ja", "ro", "ko", "ar", "th"
    };
    static final String[] NAMES = {
            "English", "中文", "繁體中文", "Русский", "Deutsch", "עברית", "Français", "Türkçe", "Español", "Polski",
            "Italiano", "Português (Brasil)", "Nederlands", "Čeština", "Українська", "Português (Portugal)", "Svenska",
            "Dansk", "Norsk bokmål", "Suomi", "Slovenčina", "Magyar", "Ελληνικά", "Bahasa Indonesia", "Tiếng Việt",
            "日本語", "Română", "한국어", "العربية", "ไทย"
    };

    private static Resources words;
    private static String spoken;

    private Words() {
    }

    static String text(Context context, int id) {
        return of(context).getString(id);
    }

    @SuppressWarnings("deprecation")
    static Locale locale(Context context) {
        return of(context).getConfiguration().locale;
    }

    static String name(String code) {
        for (int i = 0; i < CODES.length; i++) {
            if (CODES[i].equals(code)) {
                return NAMES[i];
            }
        }
        return code;
    }

    static void turn(View view) {
        if (Build.VERSION.SDK_INT >= 17) {
            direction(view);
        }
    }

    @TargetApi(17)
    private static void direction(View view) {
        view.setLayoutDirection(of(view.getContext()).getConfiguration().getLayoutDirection());
    }

    private static Locale parse(String code) {
        int dash = code.indexOf('-');
        return dash < 0 ? new Locale(code) : new Locale(code.substring(0, dash), code.substring(dash + 1));
    }

    private static synchronized Resources of(Context context) {
        String code = new Options(context).language();
        if (Build.VERSION.SDK_INT < 17) {
            return replaced(context.getResources(), code);
        }
        if (code.length() == 0) {
            return context.getResources();
        }
        if (words == null || !code.equals(spoken)) {
            words = translated(context, parse(code));
            spoken = code;
        }
        return words;
    }

    @TargetApi(17)
    private static Resources translated(Context context, Locale locale) {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(locale);
        return context.getApplicationContext().createConfigurationContext(configuration).getResources();
    }

    @SuppressWarnings("deprecation")
    private static Resources replaced(Resources own, String code) {
        Locale locale = code.length() == 0 ? Resources.getSystem().getConfiguration().locale : parse(code);
        if (!locale.equals(own.getConfiguration().locale)) {
            Configuration configuration = new Configuration(own.getConfiguration());
            configuration.locale = locale;
            own.updateConfiguration(configuration, own.getDisplayMetrics());
        }
        return own;
    }
}
