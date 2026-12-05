# The blank sheet

Click anywhere and write (decision 352; the owner, 2026-11-15 and 16: "we should be able to click in the middle of a line and
write there directly", not with spaces, "we have to keep the note light", then the mock-up agreed). Both apps, one set of rules,
kept in a shared Android-free class, Boxes, with its tests (BoxesTest).

## What the person sees

- A click (PC) or tap (phone) on empty paper puts the cursor in the page's own writing: at the end of the line clicked beside,
  or on new lines down to the click under the writing (decision 267). It never makes a box (the owner, 2026-12-01: "Even when
  we input text, it seem if we are not at the line first position, it put it in a box, this is quite annoying. The box should
  only be accessible form a right click, paste in a box"). Typing and pasting go in the page.
- A **box** is made only when asked for: a right-click (PC) or a hold (phone) on empty paper, to the right of a line's words or
  below the last line, offers **Write in a box** and **Paste in a box** (the clipboard's words, on one line; or the picture
  copied, see "A picture in a box"). Nothing is added
  to the note until the box has words. On the phone that menu begins with the page's own **Paste**, when something is copied
  (decision 368), as the PC's right-click has it.
- A box is words placed on the paper at that spot. Its dashed edge shows only while it is written in or pointed at; otherwise
  it is words on the paper like any other.
- A box is moved by the dots on its left (dragged, on the PC and on the phone). It snaps to a line.
- A box left empty is gone when the cursor leaves it. Enter in a box ends it (the cursor goes back to the page under it).
- A click or tap on a box's words writes in it; Backspace at its start does nothing more than in a line.

## How a box is kept

In the tab's own text, as tabs are (`=== Name ===`), so sharing, merging, search, backups, history and the writers' colours
need nothing new. Each box is one line at the end of its tab:

    ⌖ 3 60 Budget: 40 €

- `⌖` then the **row** (0 is the tab's first line) and **how far across**, in percent of the paper's width (0 to 90), then
  its words. One line: a box holds one paragraph.
- Box lines are the last lines of their tab, after its words, in the order made. A line starting `⌖ ` with two numbers is a
  box wherever it is, so a merge that moves one does not lose it.
- An older Mininotes shows these lines as they are, after the tab's words: the words are still there, readable.
- A line counts as a box only with words after the two numbers; the row is kept from 0 to 9999. A line typed in that exact
  shape becomes a box the next time the tab is read.

## Where a box is drawn

- Its row is a line of the page: the y of that line of words, or below the last line, one ruled line per row past it.
- Across: at its percent of the paper's width. If that line's words reach it, it starts just after them; if no room is left
  on the line, it goes to the first empty row below.
- Its words wrap at the paper's right edge. Narrow screens keep the row and the percent; only the wrapping changes.
- A box whose words wrap needs room on every row it covers, from where it begins to the paper's edge, so it never covers words
  or another box.
- Writing in the page that adds or removes lines above a box moves its row with them, so it stays beside its words. Lines
  added or taken out at the page's end move no box: writing down to the empty paper beside a box keeps it where it is.

## A picture in a box

Decision 375 (the owner, 2026-12-04: "We should also be able to past in box, images included", and "the text written in the
note is moved around the picture").

- **Paste in a box** with a picture copied keeps the picture with the note and puts it in a box on that row.
- It sits at the left of the paper on its row, a third of the page wide (Larger: half; never the whole page, which Paste on the
  page gives). The page's words on the lines beside it begin after it, and run under it across the whole page again.
- A tap or a click on it: **Open**, **Larger** / **Smaller**, **Drag to move** (phone) or **Move up** / **Move down** a line
  (PC), **Remove from the text** (the file stays among the note's files). It is not written in.
- It is carried anywhere on the page (decision 376): on the phone after Drag to move, or held then moved; on the PC dragged
  with the mouse. It is kept on the line it is let go on, as far across as it was let go. At the edge the words run beside
  it. Away from the edge, the phone parts the page's words either side of it (the last space before it on each line is drawn
  wide; the words are not changed); the PC puts it beside the words where they leave room, else on the first rows under.
- Kept as a box whose words are the picture's line (PICTURES.md): `⌖ 3 0 ![Beach](mininotes:file/9f1c…?w=33)`. Drawn as a
  picture only where the note has that file; otherwise it is a box of those words.
- Two pictures whose lines meet go one under the other, by row. Boxes of words keep clear of a picture as of each other.
- Beside right-to-left words the phone draws it at the right, where those lines begin; the PC keeps it at the left.
- As text (Copy all, Send as text, the preview) it says `[picture: Beach]`, in the language in use.

## Everywhere else

- **Search** finds a box's words (they are in the text). The find bar's match inside a box puts the cursor in the box.
- **Copy all, Send as text, Send with Parlons!, export:** the box lines come after the tab's words without the `⌖ row %`,
  each on its own line.
- **The note's preview on Home** and **Recent** show the tab's words; a box's words only where the tab has none.
- **Per-tab looks** (decision 349) apply to boxes as to the page: size and writing lines.
- **Read only** notes show boxes; they cannot be made, moved or changed.
- **Private spaces** keep the same format.
- **Limits** count a box's line as any line.

## Not in this round

- Boxes with several paragraphs, resizing a box's width, words either side of a picture on the PC.
- Drawing.
