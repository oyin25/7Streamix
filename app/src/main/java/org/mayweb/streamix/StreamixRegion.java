package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;

/**
 * The viewer's country. Drives the country rows on Home, the Top 10 rail and
 * the country-specific YouTube shelves, so no single country is the default
 * flavour of the app.
 *
 * Until the viewer picks one, the country is detected from the SIM / network /
 * device language. "ZZ" means Worldwide (no country rows).
 */
public final class StreamixRegion {

    public static final String GLOBAL = "ZZ";

    private static final String PREFS = "streamix_region";
    private static final String K_CODE = "code";
    private static final String K_CHOSEN = "chosen";
    private static final String K_SPORT_PROMPTED = "sport_prompted";

    private static volatile ArrayList<Country> cache;

    private StreamixRegion() {
    }

    public static final class Country {
        public final String code;
        public final String name;
        public final String flag;
        public final String search;

        Country(String code, String name) {
            this.code = code;
            this.name = name;
            this.flag = flagFor(code);
            this.search = name.toLowerCase(Locale.getDefault()) + " " + code.toLowerCase(Locale.US);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------------
    // Reading / writing
    // ---------------------------------------------------------------------

    public static boolean hasChosen(Context context) {
        return context != null && prefs(context).getBoolean(K_CHOSEN, false);
    }

    /** Chosen country, or the detected one until the viewer chooses. */
    public static String getCode(Context context) {
        if (context == null) return GLOBAL;

        SharedPreferences prefs = prefs(context);
        if (prefs.getBoolean(K_CHOSEN, false)) {
            String saved = prefs.getString(K_CODE, "");
            if (saved != null && !saved.isEmpty()) return saved;
        }
        return detect(context);
    }

    public static boolean isGlobal(Context context) {
        return GLOBAL.equals(getCode(context));
    }

    public static String getName(Context context) {
        return nameFor(getCode(context));
    }

    public static void set(Context context, String code) {
        if (context == null) return;

        String clean = code == null ? GLOBAL : code.trim().toUpperCase(Locale.US);
        if (clean.isEmpty()) clean = GLOBAL;

        prefs(context).edit()
                .putString(K_CODE, clean)
                .putBoolean(K_CHOSEN, true)
                .apply();
    }

    public static boolean sportPrompted(Context context) {
        return context != null && prefs(context).getBoolean(K_SPORT_PROMPTED, false);
    }

    public static void markSportPrompted(Context context) {
        if (context != null) {
            prefs(context).edit().putBoolean(K_SPORT_PROMPTED, true).apply();
        }
    }

    // ---------------------------------------------------------------------
    // Detection and names
    // ---------------------------------------------------------------------

    public static String detect(Context context) {
        String code = "";

        try {
            TelephonyManager manager = (TelephonyManager)
                    context.getSystemService(Context.TELEPHONY_SERVICE);
            if (manager != null) {
                code = manager.getNetworkCountryIso();
                if (code == null || code.trim().isEmpty()) {
                    code = manager.getSimCountryIso();
                }
            }
        } catch (Throwable ignored) {
        }

        if (code == null || code.trim().isEmpty()) {
            code = Locale.getDefault().getCountry();
        }

        code = code == null ? "" : code.trim().toUpperCase(Locale.US);
        return isValid(code) ? code : GLOBAL;
    }

    public static boolean isValid(String code) {
        if (code == null || code.length() != 2) return false;
        for (String iso : Locale.getISOCountries()) {
            if (iso.equals(code)) return true;
        }
        return false;
    }

    public static String nameFor(String code) {
        if (code == null || code.isEmpty() || GLOBAL.equals(code)) return "Worldwide";

        String name = new Locale("", code).getDisplayCountry(Locale.getDefault());
        return name == null || name.trim().isEmpty() ? code : name.trim();
    }

    public static String flagFor(String code) {
        if (code == null || code.length() != 2 || GLOBAL.equals(code)) {
            return "\uD83C\uDF0D";
        }

        int first = Character.codePointAt(code, 0) - 'A' + 0x1F1E6;
        int second = Character.codePointAt(code, 1) - 'A' + 0x1F1E6;
        return new String(Character.toChars(first)) + new String(Character.toChars(second));
    }

    /** Every country, sorted by name. Built once; cheap to reuse. */
    public static ArrayList<Country> all() {
        ArrayList<Country> local = cache;
        if (local != null) return local;

        ArrayList<Country> list = new ArrayList<Country>();
        HashSet<String> seen = new HashSet<String>();

        for (String code : Locale.getISOCountries()) {
            String name = nameFor(code);
            if (!name.isEmpty() && seen.add(code)) list.add(new Country(code, name));
        }

        Collections.sort(list, new Comparator<Country>() {
            @Override
            public int compare(Country a, Country b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });

        cache = list;
        return list;
    }
}
