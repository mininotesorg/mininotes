# Pictures in the writing

Text and pictures together, as other note apps have them (decision 353; a person using Mininotes, 2026-11-16: "Can
Mininotes support mixed text and image editing like traditional note-taking apps?"; the owner, 2026-11-17: "take fully into
account [this] message, making sure we can provide the needed functionalities"). Both apps, one set of rules in a shared
Android-free class with its tests.

## What the person sees

- **Put a picture here:** in a note, the picture comes where the cursor is, on a line of its own, as wide as the page (or as
  wide as the picture, when it is smaller). The words after the cursor go under it. A tall one is drawn at most one and a half
  page widths tall, narrower to keep its shape, on both apps (PictureLines.tallest; the PC held it to 1000 pixels until 0.4.065).
- The ways in: the paperclip's **Picture here** (phone: the gallery or the camera; PC: a file), a picture **pasted** into the
  page, a picture **dropped** on the page (PC) or **shared into** an open note (phone).
- A tap or click on a picture chooses it: an outline shows, with **Open**, **Smaller** / **Larger** (a third, half, whole page
  width), **Move up** / **Move down** a line, and **Remove from the text** (the picture stays among the note's files).
- Backspace just after a picture, or Delete just before it, takes it out of the text the same way, nothing lost: the file
  stays among the note's files until removed there.
- The writing lines run under and after a picture as under words; a picture takes as many lines as its height needs.

## How it is kept

As a line of the tab's words, in the form Markdown uses for a picture, so any app reading Markdown shows it as one:

    ![Beach](mininotes:file/9f1c2e…?w=100)

- `mininotes:file/<id>`: the note's own attached file with that id (FILES.md). The file travels as every attachment does:
  sharing, merging and receipts need nothing new.
- `?w=` is how wide it is drawn, in percent of the page: 33, 50 or 100. Missing means 100.
- The words in the brackets are what is said for it (screen readers, an older app, a copy as text): the file's name without
  its ending, until the person writes something else.
- A line of that exact form is a picture wherever it is. Anything else, including a picture line with a file the note does not
  have, is shown as words, so nothing is ever hidden.
- An older Mininotes shows the line as words and the picture among the note's files, as today.

## Everywhere else

- **The note's files** list every picture, those in the text marked "in the text".
- **Search** finds what is said for a picture.
- **Copy all, Send as text, Parlons!:** the picture line becomes `[picture: Beach]`; sending the note as a file keeps the
  Markdown line and sends the pictures with it.
- **Translate** leaves picture lines as they are.
- **Read only:** pictures shown and opened, not moved or removed.
- **Boxes** (SHEET.md, "A picture in a box"): a box may hold a picture, at the paper's left with the words beside it (decision
  375). A picture line of the writing is never a box.
- **Limits:** a picture line counts as its characters; the picture counts against the note's files as an attachment does.

## Not in this round

- Cropping, drawing on a picture. Words beside a picture: only for a picture in a box (SHEET.md).
