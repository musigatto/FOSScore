# PDF score recognition: roadmap and progress

Module `:pdfscore` reads a score drawn in a PDF (or, later, in a scanned image) and writes it as
MusicXML, so a PDF can be played, followed, transposed and re-laid out like a MusicXML score. The
prototype branch `proto/pdf-to-musicxml` wires it into the app (viewer menu ›
"Convert to MusicXML").

Measurements below come from a private corpus (scores engraved by the maintainer in MuseScore,
exported as PDF and as MusicXML; never committed) and from free fonts. "Staff-measures right" is
the share of (staff, measure) cells whose content equals the reference MusicXML's.

## Track 1: vector PDFs with a music font

Music symbols are font glyphs, named by their SMuFL code points.

| Feature | State |
|---|---|
| Staves, systems, braces, barlines | done |
| Clefs, keys, time signatures, mid-piece changes | done: keys and times 100 % |
| Pitches, accidentals (drawn and in force) | done: 98–100 % of staff-measures |
| Durations, dots, voices, tuplets, grace notes, staccato | done: 98–100 % |
| Beams (begin/continue/end/hooks) | done: 99 % |
| Octave lines (8va/8vb/15ma) | done |
| Ties | done: 99–100 % |
| Double and final barlines | done |
| Arpeggios, fermatas | done |
| Metronome marks (tempo used by playback), tempo/expression words | done |
| Lyrics | done: 92–97 % of sung measures (Lucie, every font), syllables and hyphens; 2026-12-01: each line of lyrics a verse (verse 1 nearest the staff), a syllable with no note under it kept where it is written (sung on a hidden, silent note of its own voice, timed by its place in the measure), nothing under a keyboard's left hand: Je suis malade 37 -> 100 / 102, a third score 2 -> 26 / 29 |
| Part names, title, composer and lyricist | done: read on every SMuFL-font score of the corpus |
| Repeat barlines (played twice) | done: as the references, with and without fonts |
| Endings (1st/2nd time), segno/coda, D.C./D.S./Fine/To Coda (MusicXML sound jumps) | done on synthetic pages (the private corpus has none with fonts); without fonts: segno/coda read, ending numbers wait for OCR; one false segno on one score |
| Sustain pedal ("Ped." and star, pedal lines), played | done 2026-12-01: Lucie 9 / 11 pedal measures right in every font; also without fonts (Pas de boogie woogie) |
| Slurs, dynamics, tuplet brackets | later |

## Track 2: vector PDFs without fonts ("printed to PDF")

Every symbol is a filled outline with no name; each fill is compared with the reference fonts'
symbols (Bravura and Leipzig, shipped with the app) at the staff's scale.

| Feature | State |
|---|---|
| Music symbols by their look | done: pitches 96–100 %, durations 90–99 %; a head far from the staff counts only on ledger lines (chord symbols drawn as outlines are no notes) |
| Text drawn as outlines (lyrics, titles, tempo numbers) | OCR with Tesseract (Tesseract4Android, Apache-2.0): tempo numbers, endings, words over the music; lyrics 2026-12-01: the lines of lyrics under each staff and over the top one, each syllable (one fill) set apart in one picture a line and read at once, each word read given back to its syllable's place. Measured on the PC with Tesseract 5 and the app's fast data: Un homme heureux 0 -> 31 / 48 sung measures, J'te l'dis 0 -> 19 / 39, Lettre à France 0 -> 13 / 24, nearly every syllable read and placed; what is left is mostly the OCR (apostrophes lost, "ç" read "c") |
| Speed on the Tab 3 (3 pages) | 23.9 s → 9.1 s: MuPDF SVG read by a tag scanner (5 s → 0.8 s a page), reference shapes kept in the cache (6.4 s → 0.1 s) |

## Track 3: scanned scores (bitmap, 300 dpi and more)

| Step | State |
|---|---|
| Research prototype (Python): staves, deskew, staff-line removal, segmentation, kNN classifier | done: staves 100 %, symbols ≈97 % P/R on degraded renders |
| Test set (300 dpi renders of the private corpus) and free training set (random music engraved by Verovio in its free fonts) | in progress |
| Comparison with Audiveris (AGPL-3.0 OMR engine) as a reference | done 2026-11-18: not embeddable (AWT/Swing, Java 25, 8 GB heap, 13–115 s a page on the PC); far better on our renders (lucie3 258/262 clean, 258 scan, 256 rough; malade 205/220; msg 66/66). Kept as a PC-side benchmark and second opinion; its staff/barline, head-template, key and octave-line builders are ideas to borrow (same licence); chosen 2026-11-18 as the PC benchmark |
| OCR (text drawn as outlines, scans) | first use done 2026-11-18: the number of a metronome mark printed without its font (`OutlineText` says where, the app draws it in gray and Tesseract reads it; Tab 3: "= 70", "= 66", "= 100", "= 55", "= 63" read, Savoir aimer plays at ♩ = 70). Next: tempo words, measure numbers, the text of scans. Tesseract4Android chosen 2026-11-18 (module `:ocr`, tessdata_fast eng/fra/ita/deu downloaded by the build and checked; the APK grows from 99 to 132 MB with four ABIs: ABI splits to consider); evaluated 2026-11-18: Tesseract4Android 4.9.0 (Apache-2.0, x86 included, minSdk 21, ~7.5 MB a ABI + 9 MB tessdata_fast eng/fra/ita/deu) recommended, in its own module; PaddleOCR (ONNX) better on italic tempo words and scans but ONNX Runtime is 36–43 MB and minSdk 24 |
| Kotlin port, whole page (`pdfscore.bitmap`, `BitmapPage.read`: gray image + dpi → `PageDrawing`) | done: every stage of the spec, the kNN model shipped in the module's resources (CRC checked); the golden blobs and both golden pages (clean, rough) match the Python reference exactly; ~40 ms on the 1300 × 309 golden crop, 0.45–0.85 s a 300 dpi page on the PC |
| Reading scans with the PDF readers (`ScoreReader` unchanged) | first results: ledger lines and evenly spaced staff lines added to the page model; one private score's clean render 257 / 262 staff-measures with the right pitches, the other renders far lower (octave lines, keys, a missed barline shifts the measures) |
| The app's scan reading | done 2026-11-18 (proto): a page holding a picture and no drawn staff is drawn in gray (300 dpi, at most as wide as A4) and read by `BitmapPage`; Halleluya (7 pages, A3, strips): 112 measures in 91 s on the Tab 3, played. Two parts found for one piano (no brace on scans) |
| Streaming, system by system (STREAMING.md) | next |
| Audiveris as the PC benchmark | set up 2026-11-18: `PrivateScansProbeTest -PpdfscoreOut=<folder>` writes our MusicXML, `D:/FOSScore-eval/scripts/bench.py` compares it and Audiveris's with the reference (staff-measures right, strict and after aligning the measures). Baseline on the 9 private renders (3 scores × clean, scan, rough): FOSScore 683 strict / 1123 aligned, Audiveris 1563 / 1566. The gap between strict and aligned says first: barlines missed or added shift every measure after them (lucie3 rough 12 strict, 191 aligned) |

## App and MusicXML format

Decisions (maintainer, 2026-11-18):

1. Only the PDF shows in the library. The MusicXML is its companion, used to play it, for the MIDI
   and MusicXML exports, for a transposition the user asks for, and for a zoom (re-layout) the user
   asks for to read better.
2. Decoding starts at the PDF's import, in the background at low priority. The play button starts
   it at once if it has not started yet; playback then begins immediately, as decoding is much
   faster than the music and the player takes notes as they come.
3. The companion goes into the library export by default (an export setting may come later).
4. Doubts and errors: an editor of the MusicXML (both versions zoomed line by line side by side, to
   compare and correct) is for a second stage, not the first version.
5. PDF annotations kept in the MusicXML view (or a show/hide setting): a later improvement, not in
   the first PR.
6. Files first while developing; once it works, the PR brings the Room schema change for a clean
   integration.

The Score layout panel on a PDF (maintainer, 2026-11-18, later): the panel a MusicXML score
has (parts played or not where several sound together, MIDI sounds, transposition heard and
written, display zoom) for a PDF's music too.

Maintainer, 2026-11-20 (next, in this order of value):
1. The playback menu of a MusicXML score on a PDF, from its companion: the parts played, the
   transposition heard, the instrument of each part.
2. The layout panel on a PDF too, the companion being there: either the same panel or one with a
   PDF / MusicXML view choice. It gives the zoom, the transposition written, where the lyrics go
   and the voices shown.
3. The MusicXML view of a PDF laid out by default close to the PDF: the same size, the same number
   of staves a page (a zoom worked out from the PDF's staff space and systems a page).
4. Later, maybe a separate PR: a display option to show or hide the annotations.

Maintainer, 2026-11-20, what the PR to musigatto waits for (reading quality is no longer blocking):
1. A smooth playback bar everywhere (MusicXML scores, and PDFs, which follow their companion but
   place notes their own way): no jumping back and forth. Built first on the measures (barlines,
   their time from the time signature, local changes included, and the tempo), then on the beats
   within them for a finer speed. Done 2026-11-20 (BarPath on the measures played: each crossed in
   its own time, the notes of the measure only, in an order that goes right): to be seen on the
   Tab 3.
2. A clean PDF user interface: the playback band first (sounds and playback settings usable at
   once), then the layout menu, shown but greyed until the PDF is fully read.

Maintainer, 2026-12-01 (Halleluya still has many reading errors, fewer than at first; comparing
the PDF with the MusicXML is hard today):

Now, in this order:
1. Piano sustain pedal: read its start and end (the "Ped." mark and its release star, or the
   pedal line and its notches) and play it (MIDI controller 64 on the part's channel).
2. Lyrics on every kind of PDF: today they reach the MusicXML only when the PDF draws them with a
   font. Without fonts and on scans they are outlines or ink, to read with the OCR; what matters
   is their place against the notes, on the measure's horizontal scale (each syllable under its
   note).
3. Then the branch's history folded into a few commits in an order a reviewer can follow: a PR
   cannot hold hundreds of commits, most of them fixes of the implementation itself.

Next stage:
- A "Compare / Correct" view of the PDF and the MusicXML read from it. Today the comparison means
  switching views, the score starting again from its first page, turning pages by hand. The view
  puts each system of the PDF (one or more staves: two singers and a piano's two staves give four
  lines, with their lyrics) above the same system laid out from the MusicXML, measures aligned
  one above the other.
- In a second step that view corrects the reading: notes added or removed, ties, sharps and flats,
  tempo changes missing or wrong. The annotation tools (only graphic today) can be reused to edit
  the MusicXML.

Later, more to read and to play:
- Accents (the horizontal V over or under a note): played louder than the notes around it.
- Crescendo and decrescendo (hairpins and their words) and the dynamics they lead between.
- Tempo words such as "Rall." or "rit." (the music slows down) and "a tempo".

Steps: (1) companion file and playback from it, (2) red bar on the PDF, (3) streaming decode while
playing, (4) the MusicXML view on demand (transposition, zoom), (5) instruments, (6) annotations.

Design notes:

- Playback that starts at the user's click, the score being decoded system by system while it
  plays (decoding is much faster than the music).
- The MusicXML kept as a companion of the PDF; the PDF stays the page shown, the MusicXML view only
  when the user asks for it (transposition, re-layout).
- Parts and instruments as written left of the staves; automatic page turns; the metronome only as
  a fallback.

Progress:

| Step | State |
|---|---|
| 1. Companion and playback | done 2026-11-18 (proto/pdf-to-musicxml): the MusicXML kept in `filesDir/companions`, opened unseen and laid out once; ▶ on a PDF plays it, reads it first when there is none (then plays), keeps the metronome when no music was found (marked per reader version). Tab 3: Savoir aimer (no fonts) read in 8.7 s, Lucie in 6.5 s, Halleluya (scan) in 91 s. Fixed on the way: two live players made at once (bar stuck at 1). Not yet then: tempo of PDFs without fonts (needs OCR), ~17 s from read to sound (Verovio layout + MIDI: step 3 will play from the reading directly) |
| 1b. Reading at import, companion in the export | done 2026-11-18 (proto): the library's PDFs read in the background, newest import first, on a thread at the background priority, page by page while the tablet is left alone and nothing plays; ▶ on a PDF being read waits for that reading and hurries it, on one not read reads it at once. One MuPDF lock for the process (the viewer and the background reading take turns). Companions named by the PDF's MD5 (they survive export/import), in the export by default (`companions/<hash>.musicxml` and `.places`), deleted with their sheet. Tab 3: the 19 PDFs of the library read in about 5 minutes, export with 19 companions |
| 2. Red bar on the PDF, page turns | done 2026-11-18 (proto): the places of the notes on the PDF kept beside the companion (`ScoreReading.followPlaces`, `CompanionPlaces`); the bar and the page turns follow `MusicPlaces` (a MusicXML layout or a PDF's companion). Tab 3: Je suis malade plays from its PDF with the bar on the notes, the half page turns at measure 19 and the page at 32. Seen on the way: a PDF engraved by Verovio (staff lines drawn measure by measure) is read with its first system cut (14 of 16 measures): to fix on track 1 |

## Reading problems reported (maintainer's tests on the Tab 3)

Kept here as they are reported; worked on in the order that helps playback most, not the order
they came in. Each fix gets a test seen failing first, and is measured on the private scores and
the benchmark before it is installed.

| # | Score (kind) | Problem | Cause found | State |
|---|---|---|---|---|
| 1 | J'te l'dis quand même (no fonts) | the bar goes back and forth, notes played late | voices longer than their measure: a rest over a chord put every other note in the chord's voice; lyric hyphens between the piano's staves and flat beam hooks read as whole rests | fixed 2026-11-18 (reader 4): voices by stems, rests out of the staff need a ledger line, rectangles held by a stem are hooks, the writer cuts what goes past the measure. 113 / 114 measures with the right rhythm |
| 2 | Je veux être un homme heureux (no fonts) | measures 8, 14, 18, 30, 36, 40 end on a sixteenth lasting 2-3 beats | same as 1 (false half and whole rests); an open viewer kept the companion of the older reader | fixed 2026-11-18: all 52 measures exactly 4 beats in Verovio; a companion read again is opened at once. To check on the Tab 3 |
| 3 | Je veux être un homme heureux (no fonts) | half page: a system cut by the half-page line; the turn came at the end of 22 instead of 19 (and 35 instead of 33) | the follow counted a note as shown by its head, not by its system | fixed 2026-11-18: a system the cut goes through is in neither part. Next: place the cut between systems with the companion's places when the blank bands miss |
| 4 | Lettre à France (no fonts, LilyPond) | one head with two stems (melody up, sixteenths down) | a head goes to one stem only: the other voice loses the note (also the missing second voice of Je veux être un homme heureux, measure 8) | fixed 2026-11-19: a head with a stem up on its right and one down on its left is a note of both chords, struck together. Lettre à France 71 -> 74 / 92 |
| 5 | Lettre à France | triplet "3" without bracket read as plain eighths; one "3" per six sixteenths (LilyPond) | the "3" is an outline (no font): not read | fixed 2026-11-19: a tuplet's number printed without its font is named out of the staff (classifier: 0.89-0.91 on Lettre's), the beam under it makes the tuplet |
| 6 | Lettre à France | in 4/4 there must be exactly 4 beats between two barlines | consequence of 4 and 5 (the writer now cuts what goes past) | fixed 2026-11-19 (ImpliedTuplets): a voice too long whose beamed groups of 3, 6... equal notes, made triplets, take off exactly the excess has them as triplets (LilyPond prints one "3" for some groups only). Lettre à France 75 -> 82 / 92 |
| 7 | Lettre à France | multiple repeats: "1. 2." (24-28), "3." (29) with To Coda, coda at 31, `:|` at 46, "4." (30) the end | ending numbers and "To Coda" are outline text; and Verovio cannot play this form even from MuseScore's own MusicXML (no To Coda, endings of several passes wrong); MuseScore exports the ending numbers wrong (number="2" for "1. 2.", "3" for "4.", the text is right) | play order done 2026-11-19 (Unfold in :musicxml, MIDI and timing map made from the score unrolled; notes with stable ids): MuseScore's export plays 1-28, 17-28, 17-23, 29, 31-46, 17-23, 30. Endings and words over the music read by OCR on PDFs without fonts (reader 8; Strokes: LilyPond draws brackets as thin fills; endings found up to 9 spaces over the staff, over the lyrics: Lettre's "1. 2.", "3.", "4."). To check on the Tab 3 (it locked at night): D:/FOSScore-builds/fosscore-proto-1119-reader10.apk |
| 8 | Savoir aimer (no fonts) | a repeat and a jump missed | the "2." ending and "3. To Coda" are outline text; a false segno | endings and words read by OCR 2026-11-19 ("2." found on page 2); its two segnos and coda are real; the false segno was J'te l'dis's (0.71): signs named from 0.8 only (reader 11). To check on the Tab 3 |
| 9 | Au clair de la lune (engraved by Verovio) | first system read cut, 14 of 16 measures, bar shifted | Verovio draws staff lines measure by measure: one staff segment seen per system | fixed 2026-11-19 (reader 10): the pieces of a staff line at one height (within 0.3 point) are joined left to right; 16 / 16 measures, 48 / 48 staff-measures right |
| 10 | Halleluya (scan) | two parts for one piano | no brace found on scans | fixed 2026-11-20 (reader 16): ink all along the left of two staves of a system is a brace (the scan model names none); Halleluya, Message personnel and Je suis malade read as one piano |
| 11 | every PDF (Tab 3) | ▶ silent 5 to 10 s, music already read | measured on Lucie: layout 3.3 s, then 13.2 s before the MIDI: the engine makes it after a first page is drawn, and a companion is never drawn (15 s wait); each new reading emptied the cache; ▶ before the companion was open read the PDF again | fixed 2026-11-19: companion opened sound first, prepared after its reading, ▶ waits for it instead of reading again, no layout to play (the timing map comes with the MIDI). From the tap on a score in the library: ready to play 2.1 s, warmed up 4.9 s (about 20 s before) |
| 12 | Halleluya (scan, no MusicXML of it) | the bar goes back, measures too short or too long; the treble clef's loop seems read as a note; first system the worst | to analyse (track 3); Audiveris's reading installed on the Tab 3 as "Halleluya (Audiveris)": judged unusable by the maintainer (2026-11-19: repeats that are not in the score, the bar followed them while the sound went on), not a reference | in progress 2026-11-20 (reader 19): heads named under 0.45 left out, a head over 30 % of a surer one is the same head: scan benchmark 699 -> 708 / 1168; Halleluya one piano, 49 of 113 measures with a voice not filling it. What is left, by how far the voices are from 3/4: an eighth short 17, an eighth too long 13, a sixteenth 8, three eighths short 7, five sixteenths too long 7. Tried and left: half heads without a stem line left out or made black (the stems of half notes are often not found: 638), stems of head-named blobs drawn (no change), a lone quarter in a voice an eighth too long made an eighth (no change). Next: the eighth rests missed, the flags apart from their stem (Audiveris)  Also tried: an accidental as small as a head made a head (it lacked its stem: a quarter, and the implied triplets then filled the measure wrongly); parentheses of heads (23 in Halleluya, next to none in a piano score) made flags: no change, they lie by the head, not at the stem's end where flags are read. No implied triplets in 6/8 any more (17 false ones in Halleluya): 51 measures not filling, the rhythm of the rest right. |
| 13 | J'ai encore rêvé d'elle | ▶ sounds after 4-5 s although the tablet was idle for hours: "at once" means under half a second | tested on the timemap2 build (00:08), without #11's companion opened sound first; even with it, the live player and the sound bank warm up after the tap | fixed 2026-11-20, measured on the Tab 3 (the time from the tap to the player started is logged, FOSScore-Playback): ▶ read the MIDI and warmed the samples again (150-340 ms) and the engine edited the MIDI again (40-110 ms), all done when the score opened: both kept and reused. After a cold start of the app 470 -> 335 ms, the app running 225 -> 130 ms (63 ms seen); the audio buffer adds a few tens of ms |
| 14 | J'ai encore rêvé d'elle | measure 7 top staff: notes not read; many other notes missing | letters of the lyrics (no font) read as breve rests: two whole notes of rest pushed the notes into the next measures | fixed 2026-11-19 (reader 12): a breve rest out of the staff needs a ledger line. Voices longer than their measure 45 -> 8 |
| 15 | J'ai encore rêvé d'elle | from measure 9: the bar jumps back and forth quickly near line ends | probably voices that do not fill or overflow their measure (as 1) | fixed 2026-11-20 (reader 13-15): the bar never goes back within a measure (13); the voices that overflowed (letters of the lyrics read as rests or as notes under a ledger line, cue notes read as grace notes): this score 45 -> 0 measures with a voice too long |
| 16 | J'ai encore rêvé d'elle | quarter-note triplets (in the vocal line) read as plain quarters | ImpliedTuplets only makes beamed groups triplets; quarters have no beam, the "3" (with or without bracket) must make them | fixed 2026-11-20 (reader 14): the quarter triplets were read (19, 26, 30) but Verovio played them as quarters: the MusicXML written had no `<tuplet>` start and stop, which Verovio needs; now written for every run of one ratio |
| 17 | J'ai encore rêvé d'elle | tempo 120 where the score says 100 | the mark not read (default 120). Rule (maintainer): a tempo changed during a session holds for the session; a tempo set in the score's settings (if that setting exists) is the default; otherwise the tempo printed at the start | fixed and seen on the Tab 3 2026-11-20 (reader 18): the band shows ♩ = 100 and the music keeps it (8 measures in 18 s). The mark's note, smaller than the font's and before an "=" of two lines, is named; it stands 6.9 spaces over the staff, over the chord symbols: tempos are looked for up to 9. A tempo changed by hand holds for the session only |
| 18 | J'ai encore rêvé d'elle | grace notes (small, slashed eighth flag) not read | small heads and the slashed flag not named | fixed 2026-11-19 (reader 12): small heads on a short stem are named at 70 %; not struck with a normal note, they are grace notes (measure 40 read). To check by ear |
| 19 | J'ai encore rêvé d'elle | measure 41: a snare-drum triplet (other noteheads, "caisse claire" written under it) played on the piano | percussion heads not recognised | fixed 2026-11-21, see 35 |
| 20 | J'ai encore rêvé d'elle | measure 18: the piano's first eighth comes late | a quarter rest of the synth line (small notes, top) and an eighth rest of the piano (below, same x): the piano voice took the quarter rest instead of its eighth rest | fixed 2026-11-19 (reader 12): small heads on a short stem named at 70 %; small notes struck with normal ones are a cue voice, not grace notes; a lone rest takes the voice of the rests at its height |
| 21 | Savoir aimer (no fonts) | measure 56 goes on to 57 instead of back to 25 for the third pass; on that third pass the jump to 57 is at the end of 39 | still so with reader 11: "To" and a segno sign (56), "3. To" and a coda sign (39) were read as a segno and a coda where they stand; the "2." ending was stretched to the coda's repeat | fixed and seen on the Tab 3 2026-11-20 (reader 17): played from page 3, 52-56 then back to 25 (the bar on page 2), then from 39 on to 57. Causes: "3. To ⊕" and "To 𝄋" were dropped as lyrics (words are told from lyrics by what they say: "To" now counts), their signs are not named and the OCR reads them in the words ("3. To @", "To $": the sign read says where to go) |
| 22 | Lettre à France (Tab 3, timemap2 build) | measure 1's triplet and measure 9's rhythm wrong; notes missing, the bar back and forth; repeats wrong; from 39 the 24 sixteenths per measure cut instead of faster; after the repeat back the tempo stays at 100 (66 until 38, 100 for 39-46 only) | tested on the build before reader 7: triplets (5, 6), play order (7) not installed. Reader 11 on the PC: measure 1's triplet and 39-44 read right (t24); 45-46 still wrong (upper staff empty, lower voices too long). The tempo after a jump was a real fault of Unfold | tempo fixed 2026-11-19 (Unfold: a jump takes the tempo in force where it lands; MIDI cache 4). To check on the Tab 3 with reader 11; 45-46 to do |
| 23 | Lettre à France (Tab 3, reader 11) | eighth triplets of measures 1 and 31 missed; errors from 15 on; after the repeat at 17 the left hand wrong (a clef?); 39-46: 24 sixteenths a measure at ♩ = 100 must be sixtuplets of sixteenths, not eighth triplets, the second half note not under them; measure 45 notes wrong | the PC reading (no OCR) has 1's triplet and 39-44 right: to compare with the tablet's companion (export) | 2026-11-20: triplets of 1 and 31 and the sextuplets of 39-46 were read, but played at their written value (no `<tuplet>` in the MusicXML: fixed, reader 14); 45: the line's low notes went to the whole note's voice (fixed, reader 15; 82 -> 83 / 92). The left hand from 15 on is read right on the PC and the tablet (same reading): to listen to again with reader 15 2026-11-20 on the Tab 3 (bar on the measures): still wrong notes in 15 (mostly the right hand) and 17-18 (the left hand); 2026-11-21: a head shared by a stem up and a stem down says the stems tell the voices of its whole measure (15, 18, 21, 24 now as MuseScore's: 973 -> 997 / 1005 notes; 17, 26, 41 left) |
| 24 | every PDF (bar) | the bar glides past the end of a measure followed by a repeat (Savoir aimer 40: to the end of 41, not played); it still goes back and forth in some measures | the bar glided to the end of the line when the next notes are elsewhere; it went to the leftmost note of each onset, later notes drawn more to the left (voices read wrong) pulled it back | fixed 2026-11-19 (reader 13): it stops at the end of the measure (places keep it), never goes back within a measure played. The wrong voices themselves: 14, 15, 23 |
| 25 | Halleluya (Audiveris) MusicXML | crash at the second tap on play (twice) | Verovio 6.3 SIGSEGV in GenerateMIDIFunctor::HandleOctave: two octave lines start, one stops (not reproduced with Verovio 6.4 on the PC) | fixed and seen on the Tab 3 2026-11-20: ▶, ⏸, ▶ again, no crash, the bar follows (octave lines that never stop left out of the unrolled score) |
| 26 | every score (wish) | starting to play from a chosen place is impossible: it always starts from the beginning or the pause, even on another page | not built | done 2026-11-20, seen on the Tab 3: a long press on a measure (the maintainer's choice) plays from it, the first time it is played: Savoir aimer, stopped, a long press on 13 played from 13 (121 ms); playing, a long press on 20 jumped there. After a pause, ▶ starts at the page shown when the music paused elsewhere |
| 27 | Je suis malade (MusicXML) | ▶ slow to start; no bar on page 1, then on page 2 only, then gone | regression of 2026-11-19: the pages kept of a layout had Verovio's own note names, the music the names given by MusicXmlScore (unrolled score): the bar found no note on them | fixed and seen on the Tab 3 2026-11-20: the pages' cache name follows the music's version; both MusicXML scores of Je suis malade show the bar from page 1 and on page 3. The first ▶ after an install makes the music and the pages again |
| 28 | J'te l'dis quand même (no fonts, PC check) | measure 17 on the upper staff two octaves too low | a false bass clef change named at 0.57 (the clefs score 0.91 and more) | fixed 2026-11-20 (reader 19): clefs named by their look need 0.75; 114 / 114 staff-measures right |
| 29 | J'ai encore rêvé d'elle (MusicXML view, Tab 3) | the parts on the wrong staves: pages 1-3 show the piano on the vocal staves, a staff never used, from page 5 the left hand on the piano's upper staff | the systems have 3, 4 then 5 staves (the top voices rest on the first pages, left out); a system with fewer staves had them taken from the top | fixed 2026-11-20 (reader 21): the brace says which part a system's staves are (the braced part of its size, from the bottom), the parts left out rest there (a whole-measure rest, clef carried). Pages 1-3: staff 3 and the piano; page 4: staves 2-5 |
| 30 | J'ai encore rêvé d'elle (playback) | every part plays the piano; a flute chosen for the voice plays every part | the MusicXML read names no MIDI channel: Verovio played every part on channel 1, and the player gives a channel one instrument | fixed 2026-11-20 (`:musicxml`, for any MusicXML): a part naming no channel gets a free one of its own (never 10); MIDI cache 9 |
| 32 | J'ai encore rêvé d'elle (MusicXML view, measure 28) | stems up to the sky through the staves above | a slur's end read as a small whole head (0.47), so a grace note in the middle of the voice's beam | fixed 2026-11-21: a small whole head not struck with a normal note is no note (a grace note has a stem) |
| 33 | J'ai encore rêvé d'elle (MusicXML view, parts) | the tenor on the soprano's or the choirs' staff, the soprano on the tenor's, as the systems leave out the voices that rest | reader 21 counted the staves from the piano's brace up; the lyrics are drawn, not written, so not read | fixed 2026-11-21 (`StaffParts`): of every way to give a system's staves to the parts in order, the one where the music goes on most (pitch, last note to next one, clef, a part ending on a note going on) |
| 34 | J'ai encore rêvé d'elle (repeat, coda) | the repeat ending measure 68 does not go back to 54; the second time, To Coda at 63 jumps to 69 and on to the end | the repeat barlines were read (54, 68); the coda sign, in the margin left of the piano at 69, was not; "To Coda" was followed only after a D.S. or D.C. | fixed 2026-11-21: a coda or segno in a system's left margin marks its first measure (reader 26); "To Coda" in a plain repeat jumps the last time through (`Unfold`, MIDI cache 10). "To Coda" (drawn text) is read by the OCR on the tablet only: to check there |
| 35 | J'ai encore rêvé d'elle (measure 41) | the snare drum (x heads, "caisse claire") is played as piano | the x heads were read (0.95) and written as C5s | fixed 2026-11-21: x heads written as notes with no pitch (`<unpitched>`, `<notehead>x</notehead>`), which the player mutes (Verovio gives them the MIDI key 0); a drum sound for them is for later |
| 36 | J'ai encore rêvé d'elle (tenor, measure 40) | a small slashed eighth (a short grace note) is read as a half note | a curve beside it read as a small whole head, a grace note (fixed by reader 22); the grace note itself a quarter, its small flag not read | fixed 2026-11-21: a grace note alone (no beam, no flag read) is an eighth, written slashed (an acciaccatura) |
| 37 | J'ai encore rêvé d'elle (choirs, measure 54) | "choeurs 2° fois": the choirs should sing the second time only | words not read as a play-once mark | to do, minor |
| 38 | a score not remembered (maintainer, 2026-11-21) | a C♯ or F♯ tied to the next measure's first note read without its sharp there | the alterations of a measure were read before its ties: the tied note took the key's | fixed 2026-11-21: a note tied over a barline keeps the alteration of the note it is tied from, unless one is written on it (J'ai encore rêvé d'elle, choirs m57: C♭ read C) |
| 39 | Pas de boogie woogie, Lettre à France, Né en 17 à Leidenstadt (ties) | whole notes played again (choirs 3-4, 7-8), long arcs over the staff (Lettre 9-12), tied chords played again (Leidenstadt 15-19) | ties found by their start only, closed on the next note of their pitch written; shared heads tied in both voices; ties after a dot or from a chord with a second missed | fixed 2026-11-21/22 (readers 29-30): a tie ends on the note it was read to; several ties of one pitch may be open; the start measured from the dot or the chord's right; Leidenstadt 214 -> 234 ties, Lettre's as MuseScore's but one (18) |
| 40 | Pas de boogie woogie (8va) | the right hand an octave low under 8va | "8va" drawn as outlines (its 8 named a tuplet's number, its dashes small rectangles), and the "(8)" of a new line given to the staff above | fixed 2026-11-22: a digit 8 with dashes after it is an octave line, of the staff closest to it |
| 41 | Pas de boogie woogie (fermatas) | no fermata read | fermatas not among the symbols named in a PDF printed without fonts | fixed 2026-11-22: named when they look like one well (>= 0.8): 15 read |
| 42 | Pas de boogie woogie (pedal) | pedal marks not read | not read at all | done 2026-12-01 (`Pedals`): "Ped." and its star (font glyphs, or outlines named by their look at 0.8 and more under a staff), pedal lines under a grand staff's lower staff (thin, hooked: the end hook lets go, a notch lets go and presses again), the pedal kept down over line ends ("(Ped.)" opening a system only says so); written as MusicXML pedal directions on the staff, when the first note under the mark is struck, and played by Verovio's MIDI (controller 64). Boogie measures 1-17 as printed; Lucie 9 / 11 measures in every font (10 / 10 on lucie3); no false pedal in the corpus; scans not yet (the scan model has no pedal class) |
| 43 | Pas de boogie woogie (repeats) | expected 1-54, 19-32, 55-72, 19-52, 73-90 | read: the segno of 19 (0.785, under the 0.8 a jump sign needed), "3° fois al Coda" and its sign (a To Coda, not the coda), the segno ending 72 (a D.S.), the "2." (named a tuplet 2); page 6 two systems side by side (72 | coda) were six one-staff systems. Order expected 1-54, 19-52, 55-72, 19-52, 73-90 (the report said 19-32: to confirm) | done (19-52 confirmed by the maintainer, 2026-11-25) |
| 44 | every score (playback) | the red bar stops while the next page or half page is being prepared; manual page turns and taps on the bottom bar sometimes ignored while playing | the viewer composed again at every note and beat (20-35 ms each on the Tab 3): now only the bar and the flash; pages drawn below the main thread. Missed vsyncs 123 -> 17 in 60 s. Left: the GPU redraws the whole page each frame (10-15 ms) | done, to check |
| 45 | Je suis malade (RH, measure 40) | the natural of the D stood between the grace note and its note: 2.7 spaces, over the 2.5 a grace note may lead by; the accidental no longer counts (reader 35) | done, to hear |
| 46 | Pas de boogie woogie, Né en 17 à Leidenstadt (fermatas) | fermatas read but not played: the music should hold a little on them, every voice | the player slows down twice over each held note or rest, every voice (MidiSong.holding) | done; 2026-11-25: sixteenths held not heard, whole notes held too long: a fermata now lasts 1.5 times its value and at least a quarter more (sound cache 3), to hear |
| 47 | Pas de boogie woogie (voice, measures 14, 16) | the second voice of the staff missing (a rest and four eighths; a rest, eighth, quarter, eighth), stems up, rests shifted over the staff | | to do |
| 48 | Pas de boogie woogie (repeats) | 2nd time: misses the jump 52 -> 55 (plays 54 of ending 1); at 72 the voices of 72 and 73 played one after the other, the 3rd time jump (72 -> 19-52 -> 73) ignored | see 43 | done, to hear |
| 49 | Pas de boogie woogie (measures 23-25) | a phantom tie | done, to hear |
| 50 | Né en 17 à Leidenstadt (ties 18-19, 19-20) | the tie ended 1.4 spaces before the next chord, 2.6 before its head set off right by a second: measured from the chord now (reader 35). Also 21 (2/4): the quarter on beat 2 beside the half gets a voice of its own | done, to hear |
| 51 | Né en 17 à Leidenstadt (PDF view) | the cursor already at the start did not move the page: the notes put under the cursor by hand are sent each time | done |
| 52 | Lettre à France (LH 17, 18) | 17: the two voices of beats 2 and 4 (opposite stems) read wrong; 18: an odd silence, the low F's tie maybe not played | | to do |
| 53 | J'te l'dis quand même (LH 30, 41-42) | 30: two voices wrong, the last two eighths on the last beat; 41-42 wrong | | to do |
| 54 | Mistral gagnant (scan) | many notes missing, clef changes and time changes (6/8, 3/4, 12/8, 9/8) missed | bitmap PDF; three staves lost: their lines, drawn from 141 dpi strips, are 19 to 21.5 pixels apart and the fifth was expected from the first two; the time signatures' digits touch through a staff line and make one blob named mf, a C clef or a natural | in progress 2026-11-28: each line expected at the mean spacing of the ones before (79 -> 90 measures), a symbol as tall as the staff re-read as digits (two-digit numbers cut in two): measures with a voice not filling them 53 -> 22 of 90. Then (maintainer, 2026-11-28: still a mess from measure 3, ties all missed, arpeggios read as rests, 12/8 with a dotted quarter over the first eighth of each group read too long, left-hand clef changes missed): stems as tall as one staff are no barlines where the piano's barlines join its staves; a scan's ties passed to the readers (they were left out); a head its flag touches cut off it (eighths lost); dotted heads of a chord whose other heads have no dot are another voice's dotted quarter: 13 of 85 measures not filling; then false clefs (an octave line's 8, a 3/4) and arpeggio waves read as rests (reader 38, 11 of 85). Reader 39 (maintainer, 2026-11-28: "incomparably better", ties still missed in 2, 11, 14, 17, 21, 50, 52, a short measure 6, dotted quarters as quarters in 39): a tie whose top lies at a ledger line's height was erased as one; a rounded head was not cut off its flag; a dotted quarter's dot over the eighth under it was read as its staccato, or lay a space off its head; a dot lost in its tie parted its chord: 4 of 85 not filling. Reader 40 (maintainer, 2026-11-29, by MusicXML number: left-hand ties of 14, 17, 21 missed, first chord of 24 wrong, one note in the chord of 48, notes missing in the chords of printed 77 and 79, ties after the fermata of printed 80 missed): a tie under two heads in the space under the staff was erased as a ledger line; a tie whose ends kept stubs of a staff line was read as a fermata (a scan's fermata has its dot as a blob of its own); a tie along a staff line was cut at its legs; two ties one over the other between the staves were erased as the lower staff's ledger lines; stacked hollow heads fell apart in slanted bands once the stem was erased; a half head off its stem was played after its chord: 2 of 85 not filling. Left: 24 is read as printed (a sharp on the A under the C#, against the left hand's A); the middle head of the rolled chords (printed 48, 77) and the stack of printed 79 (bands cut evenly, not where the heads lie when a staff line cut the lowest one off); one tie of four after the fermata of printed 80; tempo marks of scans |
| 55 | Savoir aimer, La groupie du pianiste (staccato) | written on every note of a chord, Verovio drew a dot per note: on its first note only (reader 32). Played: the copy the music is made from has each staccato half its value, then a silence. The Groupie draws a dot per voice, as the PDF | done; 2026-11-25: shorter (a quarter of the value) and the silence written as invisible rests: Verovio dropped a <forward> ending a measure, the Groupie measures ending on a staccato (14, 15, 19, 20) were a sixteenth short. To hear |
| 56 | Savoir aimer (half-page view) | turned, the top of the page under the next one counted as on screen; checked on the Tab 3: whole page 2 after the jump | done |
| 57 | La groupie du pianiste (repeats) | the PDF has |: at 11 and 50, one :| at 54: by the usual rule the :| goes back to 50 and the |: of 11 is left alone. Question parked: what should be played? | done: a backward repeat goes back to each forward repeat before it in turn, to hear |
| 58 | Hallelujah (scan) | many wrong notes; the treble clef's loop read as a note; arpeggio waves missed; eighth rests of the first line's LH missed | the eighth rests are cut by the staff lines into pieces the classifier does not know (named a double flat with no confidence, an accent) | in progress 2026-11-28: staves with unevenly spaced lines found (113 -> 124 measures, 65 with a voice not filling them). Reader 40 (2026-11-30): a thin stroke slanting across a staff line kept its ink there (the eighth rests were cut in two): 59 -> 48 not filling; a note three ledger lines over a staff close under another one kept its inner ledger lines erased. Left: overlong measures 105, 106, 109, a dot read on the last G5 of 89 |
| 59 | Aux champs Elysées, Quelques mots d'amour, Mad World | playback (PDF and MusicXML) and even the metronome alone do not start, an error at the bottom | gone with reader 31 (re-tested 2026-11-25) | done |
| 60 | Quelques mots d'amour (lyrics) | lyrics very partial in MusicXML; shown between the piano staves, the PDF has them over the music (not tied to a melody) | lyrics written over a piano part that does not play the melody: most syllables have no note under them, and were lost | 2026-12-01: a syllable with no note under it is sung on a hidden, silent note (`print-object="no"`, `dynamics="0"`: Verovio draws its syllable and plays it at velocity 0) of a voice of its own, when its place in the measure says (between the notes around it, on the sixteenth); to see on the Tab 3 |
| 65 | every PDF printed without fonts (lyrics) | lyrics not in the MusicXML | their letters are outlines: never read | 2026-12-01: read by the OCR (see track 2), placed as with fonts; scans not yet (the scan's text is not read) |
| 61 | Né en 17 à Leidenstadt (voice 27, 29, 35, 37...) | the sixteenth after a dotted eighth rest played short, the notes after it early | its flag named a 32nd's (the looks are close, and no height tells them apart in every font: MuseJazz's 32nd flags are as tall as its 16th's); a voice short of its measure by the value of its one flagged note has that note a flag less (reader 36) | done, to hear |
| 62 | Né en 17 à Leidenstadt (voice 49-50) | the E tied over the line break played again | the tie stops before the double barline and the natural announcing the next line, far from the staff's end: a tie with no head after it goes on over the line break (reader 36) | done, to hear |
| 63 | Halleluya (scan, Tab 3, reader 41) | the music stops by itself in the middle of a playback, not on every playback | the PDF's music, read by an older reader, is read again when the PDF opens; when that reading ended while playing, the new MusicXML took the old one's place and a new score stops the player | fixed 2026-12-01 (proto, app): the new reading opens once the music is stopped (paused counts as playing) |
| 64 | Halleluya (scan, Bluetooth speaker) | the sound late against the bar (right on the tablet's speakers) | the bar followed the frames handed to the output, not the frames heard: a Bluetooth output holds a few hundred ms more | fixed 2026-11-30 (feature/output-latency): the output's latency taken off the bar, and a manual offset in Preferences › MIDI; to hear |
| 31 | Pas de boogie woogie (MusicXML view) | the arpeggios of the start, across several voices, read wrong | the right hand of an arpeggio going on from the left hand started with it (13/16 of a measure); small choir notes read as grace notes; an eighth rest in a whole note's voice; two whole notes side by side played one after the other | fixed 2026-11-21 (reader 28): time runs left to right on a piano's two staves; every voice fills its measure (an event moves to the voice it makes fit); small notes leading to no normal note are a voice; whole notes side by side are struck together; rests beside both stems tell the voices. Overflowing measures 9 -> 4 (14, 17, 47, 87 left) |

Speed requirement (maintainer, 2026-11-18): reading must go faster than the music at the
score's tempo (the worst case: by the time a score is chosen, looked at and started, a good part
is read already), so playback starts at once on a score not read yet and never pauses to wait
for the reading. Within that, 5 to 10 s a page, or a little more, is fine if it removes nearly all
errors: today's 0.5 to 1 s a page with many errors is not the right trade-off, Audiveris's 13 to
115 s is far too slow.

Comparison with Audiveris (maintainer, 2026-11-18; analysis done 2026-11-19, report D:/FOSScore-eval/audiveris-vs-fosscore.md, sources read at development 33e1a77): Audiveris reads much better (1563 against
683 measures right on the benchmark) but takes 13 to 115 s a page on the PC, where ours takes
0.5 to 1 s. To do: a comparative analysis of the structure and the algorithms of both (staff and
barline finding, head templates, symbol graph and its reduction, rhythm per measure), to take what
makes Audiveris right while keeping ours fast enough for the tablet; every borrowed idea measured
with `bench.py`.

What the analysis found, and the order to borrow in (each measured with `bench.py`):
- Our barlines are read staff by staff, one unbroken stroke each, never compared across the
  staves of a system: one missed barline shifts every measure after it. Audiveris projects the ink
  over the staff height (breaks tolerated), checks for ink beside a candidate (a stem with its
  head), then aligns barlines across the staves and keeps or adds them by majority
  (StaffProjector, PeakGraph, BarsRetriever, MeasuresBuilder). To borrow first.
- Eighths missed in 6/8: a flag is only read as a piece of a stemmed blob, so a flag cut from its
  stem in a scan is lost and the note becomes a quarter. Audiveris classifies what is left after
  heads, stems, beams, ledgers and barlines, tries combinations of nearby pieces and links flags
  to stems across gaps.
- A bass clef missed: cut in three pieces by the staff-line removal; Audiveris tries combinations
  of pieces at the staff start with only clef shapes allowed, and votes across the staves.
- A local repair of the measures that do not fill (a barline, a dot, a flag, an eighth rest),
  run only where a measure does not add up: Audiveris tried it globally and found it too slow.
- Keep the classifier's two or three best guesses and choose by context (Audiveris's symbol
  interpretation graph costs 0.4 % of its time); adaptive binarization; head templates on chosen
  candidates only (template matching over every pixel is 35 % of Audiveris's 33 s a page, beams
  22 %).
- The tablet's timing of our own reader is to measure before spending the 5-10 s budget.
- Tried 2026-11-19: barlines a staff misses taken from the other staves of its system (kept: the
  private PDFs and the benchmark unchanged, 699 / 1156); a barline on one staff only dropped in a
  system of three staves or more (no effect: dropped); barlines by projection alone, columns
  inked over 90 % of the staff with no head beside (reverted: "Je suis malade" 53 -> 26, chord
  stems and the system's opening line taken for barlines). Projection needs Audiveris's other
  checks with it: ink beside the candidate, alignment across the staves, the opening line left
  out.
- Measured 2026-11-28 against the vector reading of the same PDFs (544 / 548 staff-measures
  right, so it stands for the score): the scans' barlines are almost all right (3 missed, 11
  added over the 9 renders), and an added one costs every measure after it. The added ones were
  an arpeggio's wavy line (its spine, a column inked all along, made a stroke over the staff) and
  a piece of the brace read as a head before the opening clef (then the section's barline after
  the key closed an empty measure). Fixed: a barline is as wide as its ink; nothing is played
  before a system's opening clef. Benchmark 708 / 1170 -> 1126 / 1244 (no score lower); 3 missed
  and 5 added left (stems of heads not named, an arpeggio read as a stem with heads). What is
  left is mostly the notes: keys missed on the rough renders (E for E flat over whole
  stretches), octave lines, heads missed or added.