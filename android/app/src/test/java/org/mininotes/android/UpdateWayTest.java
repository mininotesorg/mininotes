package org.mininotes.android;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateWayTest {
    private static final String GH=UpdateWay.GITHUB, FD=UpdateWay.FDROID_BUILD;

    @Test public void theGithubBuildInstallsItsOwnUpdatesUnlessTurnedOff() {
        // As it always did (decision 378): on until the person says otherwise.
        assertTrue(UpdateWay.INSTALL_BY_DEFAULT);
        assertEquals(UpdateWay.Way.INSTALL,UpdateWay.way(GH,null,true));
        assertEquals(UpdateWay.Way.INSTALL,UpdateWay.way(GH,"com.google.android.packageinstaller",true));
        assertTrue(UpdateWay.switchShown(GH,null));
    }

    @Test public void turnedOffTheGithubBuildOpensTheDownloadPage() {
        assertEquals(UpdateWay.Way.PAGE,UpdateWay.way(GH,null,false));
        assertEquals(UpdateWay.Way.PAGE,UpdateWay.way(GH,"",false));
        assertEquals("",UpdateWay.storeName(GH,null));
        assertEquals("",UpdateWay.storePage(GH,null,"org.mininotes.android"));
    }

    @Test public void theFDroidBuildNeverInstallsAndGoesToFDroid() {
        assertFalse(UpdateWay.installs(FD));
        assertFalse(UpdateWay.switchShown(FD,"org.fdroid.fdroid"));
        // Whatever a switch left from another build says.
        assertEquals(UpdateWay.Way.STORE,UpdateWay.way(FD,"org.fdroid.fdroid",true));
        assertEquals(UpdateWay.Way.STORE,UpdateWay.way(FD,null,false));
        assertEquals("F-Droid",UpdateWay.storeName(FD,null));
        assertEquals("com.looker.droidify",UpdateWay.storeApp(FD,"com.looker.droidify"));
        // Its file downloaded from f-droid.org: F-Droid itself, else the web page.
        assertEquals("org.fdroid.fdroid",UpdateWay.storeApp(FD,"com.google.android.packageinstaller"));
        assertEquals("https://f-droid.org/packages/org.mininotes.android/",UpdateWay.storePage(FD,null,"org.mininotes.android"));
    }

    @Test public void aGithubBuildThatFDroidInstalledGoesToFDroidWhenTurnedOff() {
        // One key everywhere: our signed file is what F-Droid publishes, so either build may have come through it.
        assertEquals(UpdateWay.Way.STORE,UpdateWay.way(GH,"org.fdroid.fdroid",false));
        assertEquals(UpdateWay.Way.INSTALL,UpdateWay.way(GH,"org.fdroid.fdroid",true));
        assertEquals("F-Droid",UpdateWay.storeName(GH,"org.fdroid.basic"));
    }

    @Test public void aPadFromPlayAlwaysGoesToPlayAndHasNoSwitch() {
        assertEquals(UpdateWay.Way.STORE,UpdateWay.way(GH,"com.android.vending",true));
        assertEquals(UpdateWay.Way.STORE,UpdateWay.way(FD,"com.android.vending",false));
        assertFalse(UpdateWay.switchShown(GH,"com.android.vending"));
        assertEquals("Google Play",UpdateWay.storeName(GH,"com.android.vending"));
        assertEquals("com.android.vending",UpdateWay.storeApp(GH,"com.android.vending"));
        assertEquals("https://play.google.com/store/apps/details?id=org.mininotes.android",
            UpdateWay.storePage(GH,"com.android.vending","org.mininotes.android"));
    }

    @Test public void anUnknownChannelIsTakenAsTheGithubBuild() {
        assertTrue(UpdateWay.installs(null));
        assertTrue(UpdateWay.installs("something"));
    }
}
