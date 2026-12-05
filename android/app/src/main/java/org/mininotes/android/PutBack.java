// SPDX-License-Identifier: GPL-3.0-or-later
// Mininotes is free software: GNU General Public License, version 3 or later. See LICENSE.
package org.mininotes.android;

/**
 * What the small window says once a thing is put back out of the bin or the archive (the owner, 2026-12-01: "restoring from
 * the bin shows a window with a link to the item"; decision 370): where it is back, over the link that opens it.
 *
 * <p>Holds no Android types and no Swing: both apps ask it, and its rule is unit tested.
 */
final class PutBack {
    private PutBack(){}

    /** @param in the name of the folder, or of the note for a file, it is back in; null or empty for Home */
    static String said(String in) {
        return in==null||in.trim().isEmpty()?Say.t("It is back on Home:"):Say.t("It is back in “{0}”:",in.trim());
    }
}
