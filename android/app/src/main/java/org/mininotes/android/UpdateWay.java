// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

/**
 * What Update does on this phone, from the build it is, where it came from and the person's switch (decisions 377 and 378;
 * docs/FDROID.md, Phase 1).
 *
 * <p>Two builds of the same app, signed with the same key (BuildConfig.CHANNEL). The GitHub build, from the website or the
 * release page, fetches and installs its own updates, as it always did; a switch in Settings, on unless turned off, stops
 * that, and then Update opens the download page. The F-Droid build has no installer at all (its manifest takes the permission
 * out): Update opens F-Droid, which brings the update itself. A pad Google Play installed always goes to Play, which allows
 * no update but its own, and has no switch.
 *
 * <p>Holds no Android types, so it is unit tested.
 */
final class UpdateWay {
    private UpdateWay(){}

    /** INSTALL: fetched, checked and handed to Android here. PAGE: the release's download page. STORE: the store's listing. */
    enum Way{INSTALL,PAGE,STORE}

    /** The build that installs its own updates; the default. */
    static final String GITHUB="github";
    /** The build F-Droid makes from the public source: no installer. */
    static final String FDROID_BUILD="fdroid";

    /** The F-Droid clients a person may have installed it with: F-Droid itself, its basic build, and the common forks. */
    private static final java.util.Set<String> FDROID=java.util.Collections.unmodifiableSet(new java.util.HashSet<>(java.util.Arrays.asList(
        "org.fdroid.fdroid","org.fdroid.basic","com.looker.droidify","com.machiav3lli.fdroid","eu.bubu1.fdroidclassic")));
    private static final String PLAY="com.android.vending";

    /** Whether the package that installed this app is an F-Droid client. */
    static boolean fromFDroid(String installer){return installer!=null&&FDROID.contains(installer);}
    /** Whether Google Play installed this app. */
    static boolean fromPlay(String installer){return PLAY.equals(installer);}

    /** Whether this build can install anything at all: only the GitHub build (an unknown channel is taken as it). */
    static boolean installs(String channel){return !FDROID_BUILD.equals(channel);}

    /** Whether the switch is shown: on a build that installs, and not on a pad from Play, where installing here is never allowed. */
    static boolean switchShown(String channel,String installer){return installs(channel)&&!fromPlay(installer);}

    /** Where the switch stands until the person moves it: on. Installing is what the GitHub build has always done. */
    static final boolean INSTALL_BY_DEFAULT=true;

    /**
     * What Update does, from the build, who installed it (null or empty: adb, a file, unknown) and the switch. A GitHub build
     * an F-Droid client installed with the switch off goes to the client, since it is the one keeping it up to date.
     */
    static Way way(String channel,String installer,boolean installHere) {
        if(fromPlay(installer)||!installs(channel))return Way.STORE;
        if(installHere)return Way.INSTALL;
        return fromFDroid(installer)?Way.STORE:Way.PAGE;
    }

    /** The store a STORE way goes to: Play for a pad from Play, else F-Droid. */
    static String storeName(String channel,String installer) {
        if(fromPlay(installer))return "Google Play";
        return fromFDroid(installer)||!installs(channel)?"F-Droid":"";
    }

    /**
     * The store's app to open the listing in: the one that installed it, or F-Droid itself for an F-Droid build that came
     * some other way (its file downloaded from f-droid.org); empty where there is none.
     */
    static String storeApp(String channel,String installer) {
        if(fromPlay(installer)||fromFDroid(installer))return installer;
        return installs(channel)?"":"org.fdroid.fdroid";
    }

    /** The store's listing on the web, for when its app will not open. */
    static String storePage(String channel,String installer,String app) {
        if(app==null||app.isEmpty())return "";
        if(fromPlay(installer))return "https://play.google.com/store/apps/details?id="+app;
        return fromFDroid(installer)||!installs(channel)?"https://f-droid.org/packages/"+app+"/":"";
    }
}
