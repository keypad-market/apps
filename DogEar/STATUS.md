# Dog Ear: status

## Where we are
PDF reader: the owner tried it and is happy with it (2026-12-25). Version 1.0 with everything below was released in Keypad Market on 2026-12-26. The owner chose plan A: the app keeps its own copy of each file and
needs no permission. Mock-ups: docs/mockups.png.

More file types in the same app (the owner's choice), mock-ups: docs/mockups-documents.png
- Step 1, on the phone as "Dog Ear test" since 2026-12-26: Word, text, Markdown, pictures. The owner said to go on
- Step 2, done 2026-12-26: Excel and CSV

## What works
- Files: add with the phone's file manager, open from other apps, remove (asks first). The same file is not kept twice
- PDF: fit width, zoom to 16x, cropped margins, night mode, sideways, go to page, bookmarks. Crop, night and sideways count for all files;
  page, place, zoom and bookmarks for each file
- Word: headings, bold, italics, lists, tables, pictures one at a time with OK. Text: any size, encoding found or chosen in the menu.
  Both: text size, search, go to %, night mode, sideways, the place is remembered
- Excel (.xlsx) and CSV: sheets with #, the first row and column stay (more if the file says so), number formats and dates as Excel shows them,
  saved formula results, OK shows the full cell with its formula and exact value, search, go to cell. The first rows show while the rest loads
- Pictures: zoom, moving around, camera rotation, a night mode of their own
- Files with a password, damaged files, .doc, .xls and other files are refused with a message. A page that crashes the drawing process is skipped

## Measured on the phone (2026-12-25, optimized build)
- APK: 101 KB with PDF only, 167 KB with step 1, 218 KB with step 2; no permissions
- Excel sheet of 100,000 rows and 10 columns: first rows after about 5 s, all after about 65 s; the app 43 MB, the reading process 25 MB. CSV of
  400,000 rows (28 MB): first rows after 1.4 s, all after about 16 s, searching to the last row about 2 s. Opened again, both are there at once
- Memory (PSS), 356 MB scan with 400 pages: 66 to 80 MB, of which the app 28-31 and the drawing process 35-52. Flat over 60 page turns
- An 8000x8000 picture: about 61 MB
- A new page: scan 0.33-0.44 s, text 0.16 s, with measuring the margins. Moving on the same page: 0.02-0.09 s
- Copying 356 MB: about 12 s, at background priority: at full speed the phone hardly reacted meanwhile

- Text of 45 MB (620,000 lines): searching to the last line about 2 s; the app about 47 MB
- A 12 megapixel JPG at 16x: 39 MB for the drawing process at the time of measuring, 94 MB at its highest

## Not tested
- Step 1: Word files with charts or text boxes on the phone (only in the unit tests), photos from the phone's own camera, very wide tables
- Step 2: files from Google Sheets or LibreOffice, sheets with more than 10 columns, a wrong password message for other encrypted kinds
- PDFs from real life, the browser's downloads, a full phone, Android ending the drawing process while the app rests

## Left out
- Excel: charts, pictures, colors, merged cells, column widths of the file; hidden rows, columns and sheets are shown. Search looks in one sheet
- Word: headers, footers, footnotes, comments, the exact layout. Markdown: *italics* with one star
- In PDFs: text search, links and chapters (Android 11's PdfRenderer can't), files with a password
