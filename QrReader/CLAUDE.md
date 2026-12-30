# QR Reader

QR code scanner for the TCL Flip 2. House rules: ../NEW-APPS.md (no mock-ups). One library: ZXing core.
`Code.kt` pure (decode, what counts as a link), `Scanner.kt` camera, `ScreenView.kt` drawing and keys.

- Only http/https links are ever opened, and only on OK. They go to Porthole.
- Camera: fixed focus, no flash, frames 640x480. In dim light it gives about 8 fps (exposure, not decoding:
  decoding takes 40-80 ms in the debug build).
- Test builds show a made-up code: `am start -S -n io.github.djmcc34.qrreader.test/io.github.djmcc34.qrreader.MainActivity --es text '...'`
- Don't screenshot the camera screen: it shows the user's surroundings.
- The phone has the store (release-key) build. Test with the `.test` debug build.
