# Contributing

The most useful thing you can do needs no code: try Printguin with your printer and
[tell me what happened](https://github.com/Alexprox7/Printguin/issues/new?template=printer_report.md). I only own one.

**Before you attach a file**, remember that issues are public: use a blank or invented document, and hide names, addresses, serial numbers
and network details from photos and screenshots.

## Code

- Build and test as described in the [README](README.md#build-from-source). `./gradlew testDebugUnitTest` has to pass.
- Open an issue before a large change, so we can agree on it first.
- Keep it small and offline: no ads, no analytics, no connections other than the one to the printer, no new dependency for a few lines of code.
- Printguin prints; it is not a PDF editor or viewer. Tools belong here when you need them right before printing.
- New text goes in both `values/strings.xml` and `values-it/strings.xml`. If you know only one language, say so and I'll do the other.
- Files in `native/brlaser` are copied unchanged from upstream: fixes go [there](https://github.com/Owl-Maintain/brlaser).

By contributing you agree that your work is released under the [AGPL 3.0 or later](LICENSE).

Si può scrivere anche in italiano.
