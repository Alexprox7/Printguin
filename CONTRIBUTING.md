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

## Licence of your contributions

**By sending a contribution (a pull request, a patch, a translation or anything else meant to become part of Printguin) you accept what
follows. There is nothing to sign.**

- Your work stays yours: you keep the copyright and can use it anywhere else.
- It is released with Printguin under the [AGPL 3.0 or later](LICENSE).
- You also give Alexprox7, the author of Printguin, a perpetual, irrevocable, worldwide, non-exclusive, royalty-free and transferable
  licence, with the right to sublicense, to use, copy, change and distribute your contribution, on its own or as part of other works,
  **under any other terms too, including commercial and closed-source licences**, without asking you again or paying you. It covers your
  copyright and any patent of yours that the contribution needs.
- You confirm that you have the right to give all this: you wrote the contribution, and if your employer has rights to it, they agree. If
  part of it comes from someone else, say so in the pull request, with its source and licence.

What is published under the AGPL stays available under the AGPL. If you don't agree with these terms, please don't send code: opening an
issue is just as useful, and reports are not covered by this section.

Si può scrivere anche in italiano.
