# Dog Ear

A reader for PDF, Word, Excel, CSV, text and pictures on the TCL Flip 2. Read STATUS.md first. The rules for all apps are in ../NEW-APPS.md; docs/notes.md has what was found out about files on this phone.

- Build and test: `gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
- An optimized copy for trying on the phone, signed with the debug key: `gradlew assembleRelease -PtestCopy` (same ID as the debug build)
- `-PtestCopy=lab` makes a second app ("Dog Ear lab") for tests: "Dog Ear test" holds the owner's own files, only ever update it with `adb install -r`
- Plain Kotlin with tests: Pages.kt (cropping, zoom), Shelf.kt (saving), Kinds.kt (file types, encodings), Lines.kt (large text files),
  Xml.kt (safe unzipping and XML), Word.kt (Word file to a text file of blocks), Block.kt (reading those blocks), Excel.kt (one sheet to a text file
  of rows), Table.kt (writing and reading those rows, CSV), Formats.kt (Excel's number formats)
- ../Shared is a module that Zip Tie also builds in: RowsView.kt (the list screen, FilesView is one) and Dialogs.kt. After a change there, build and test both
- app/src/test/resources/excel.xlsx was made by Excel, and excel.tsv has what Excel showed in every cell: the test compares them
- FileService.kt reads and draws in a process of its own without rights; Link.kt is the connection to it. ReaderView.kt shows PDFs and pictures,
  TextReader.kt text and Word files, TableReader.kt Excel and CSV

## File map: TextReader.kt
- Opening: converting Word files, reading the lines, remembering the place
- Laying out: blocks, headings, lists, table rows, picture boxes
- Moving: jumping, scrolling, keys, opening a picture
- Searching: asking, looking in the background
- Menu: the menu, go to %, encoding
- Drawing on the screen: the text and the bottom bar

## File map: TableReader.kt
- Opening: converting a sheet, showing its first rows meanwhile
- Rows and columns: widths, what stays put, keeping the chosen cell on the screen
- Moving: keys, switching sheets, the full cell
- Searching: asking, looking in the background
- Menu: the menu, go to cell, sheets, encoding
- Drawing: the table, the strip with the cell and sheet
