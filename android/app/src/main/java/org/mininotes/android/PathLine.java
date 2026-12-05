// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

/**
 * The line under an open note's title that says where it lives (the owner, 2026-12-01: "the note name in the path with the
 * contacts collapsed"; settled 2026-12-04: "the note's name is the last step of the path line"; decision 371): the folders
 * from Home down, as each app already wrote them, then the note's own name as the last step. A note with no title is said
 * as it is everywhere, Untitled.
 *
 * <p>Holds no Android types and no Swing: both apps ask it, and its rule is unit tested.
 */
final class PathLine {
    private PathLine(){}

    /**
     * @param path      where the note is, as the app says it: "Home › Kitchen" on the phone, "Kitchen  /  Soups" on the PC
     * @param separator what stands between two steps there
     * @param title     the note's title, as typed
     */
    static String withNote(String path,String separator,String title) {
        String name=title==null||title.trim().isEmpty()?Say.t("Untitled"):title.trim();
        return path==null||path.isEmpty()?name:path+separator+name;
    }
}
