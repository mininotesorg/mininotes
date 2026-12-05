package org.mininotes.android;

import org.junit.*;
import static org.junit.Assert.*;
import java.util.List;

/**
 * Looking for a setting (decision 367): letters compared without capitals or accents, every word typed wanted, the lines
 * said in the language in use; and what the main search lists, from the real word lists, in French as the owner types it.
 */
public class SettingsFindTest {
    @After public void english(){Say.use("en");}

    @Test public void lettersAreComparedWithoutCapitalsOrAccents() {
        assertEquals("partage",SettingsFind.plain("Partagé"));
        assertEquals("reglages a voir",SettingsFind.plain("  Réglages   à VOIR "));
        assertEquals("",SettingsFind.plain(null));
    }

    @Test public void aSectionAnswersWhenEveryWordIsInItsHeadingOrItsLines() {
        List<String> lines=List.of("Synchroniser automatiquement","Envoyer les modifications");
        assertTrue(SettingsFind.answers("synchro","Synchronisation",lines));
        assertTrue(SettingsFind.answers("ENVOYER modif","Synchronisation",lines));
        assertTrue("a word in the heading and one in a line",SettingsFind.answers("synchronisation envoyer","Synchronisation",lines));
        assertFalse(SettingsFind.answers("envoyer photo","Synchronisation",lines));
        assertFalse("nothing typed answers nothing",SettingsFind.answers("  ","Synchronisation",lines));
        assertTrue(SettingsFind.answers("sync","Sync",null));
    }

    @Test public void theMainSearchFindsPartageInFrench() {
        Say.use("fr");
        assertEquals(List.of("Sharing"),SettingsFind.found("Partagé",SettingsFind.PC));
        // On the phone Show on Home says it too, with its Shared with me switch.
        assertEquals(List.of("Sharing","Show on Home"),SettingsFind.found("partage",SettingsFind.PHONE));
        assertEquals("Réglages › Partage",SettingsFind.line("Sharing"));
        // The word Settings itself: the page first, then any section that says it.
        assertEquals(SettingsFind.WHOLE,SettingsFind.found("réglages",SettingsFind.PHONE).get(0));
        assertEquals("Réglages",SettingsFind.line(SettingsFind.WHOLE));
        // One letter is not looked for; a word no section says finds none.
        assertTrue(SettingsFind.found("p",SettingsFind.PC).isEmpty());
        assertTrue(SettingsFind.found("girafe",SettingsFind.PC).isEmpty());
    }

    @Test public void aSwitchIsFoundByItsNameInEnglish() {
        Say.use("en");
        assertEquals(List.of("Window"),SettingsFind.found("show the tree",SettingsFind.PC));
        assertTrue(SettingsFind.found("dock",SettingsFind.PHONE).contains("Show on Home"));
        assertTrue(SettingsFind.found("sync",SettingsFind.PC).contains("Sync"));
    }

    @Test public void everyLineOfTheListsIsOnTheEnglishList() throws Exception {
        // A line the word lists do not have could never be found in another language.
        String english;
        try(java.io.InputStream in=Say.class.getResourceAsStream("/org/mininotes/android/words/en.json")){english=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}
        for(List<SettingsFind.Section> app:List.of(SettingsFind.PC,SettingsFind.PHONE))for(SettingsFind.Section one:app) {
            assertTrue(one.heading,english.contains("\n \""+one.heading+"\": "));
            for(String line:one.lines)assertTrue(line,english.contains("\n \""+line+"\": "));
        }
    }
}
