package org.mininotes.android;

import static org.junit.Assert.*;
import org.junit.Test;

/** The note's own name as the last step of its path line (decision 371). */
public class PathLineTest {
    @Test public void theNotesNameIsTheLastStep() {
        assertEquals("Home › Kitchen › Soup",PathLine.withNote("Home › Kitchen"," › ","Soup"));
        assertEquals("Kitchen  /  Soups  /  Leek",PathLine.withNote("Kitchen  /  Soups","  /  ","  Leek "));
        assertEquals("Home  /  Leek",PathLine.withNote("Home","  /  ","Leek"));
    }
    @Test public void aNoteWithNoTitleIsUntitled() {
        assertEquals("Home › Untitled",PathLine.withNote("Home"," › ",""));
        assertEquals("Home › Untitled",PathLine.withNote("Home"," › ",null));
        assertEquals("Soup",PathLine.withNote(""," › ","Soup"));
    }
}
