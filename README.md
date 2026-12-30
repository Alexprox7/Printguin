<p align="center">
  <img src="docs/images/promo-hero.jpg" width="100%" alt="A phone running Printguin, a printer with a freshly printed page and a small origami penguin. Print from your phone. That's it.">
</p>

<h1 align="center">Printguin</h1>

<p align="center">
  Print, scan and photocopy from your Android phone, over Wi‑Fi or with a USB cable.<br>
  Free, open source, no ads, no account, no internet needed.
</p>

<p align="center">
  <a href="https://github.com/Alexprox7/Printguin/releases/latest/download/Printguin.apk"><img src="docs/images/get-android.svg" height="54" alt="Download the Android app"></a>
</p>

<p align="center">
  <a href="#will-it-work-with-my-printer"><b>Will it work with my printer?</b></a> ·
  <a href="#help-test-it-on-google-play"><b>Test it on Google Play</b></a> ·
  <a href="#getting-started">Getting started</a> ·
  <a href="#support-the-project">Support</a> ·
  <a href="README.it.md">Italiano</a> ·
  <a href="docs/PRIVACY.md">Privacy</a> ·
  <a href="CONTRIBUTING.md">Contributing</a>
</p>

<p align="center">
  <img src="docs/images/promo-preview.jpg" width="32%" alt="The preview of a signed agreement on the phone. See the sheet before it prints.">
  <img src="docs/images/promo-cable.jpg" width="32%" alt="A phone connected to a printer with a USB cable. No Wi-Fi? Use the cable.">
  <img src="docs/images/promo-labels.jpg" width="32%" alt="A sheet with four shipping labels. Four labels, one sheet.">
</p>
<p align="center">
  <img src="docs/images/promo-card.jpg" width="32%" alt="The front and back of a library card next to the photocopy screen. Both sides of a card, one page.">
  <img src="docs/images/promo-poster.jpg" width="32%" alt="A poster made of four sheets. Big posters, ordinary paper.">
  <img src="docs/images/promo-photo.jpg" width="32%" alt="The ID photo screen, with a paper penguin posing. ID photos, the right size.">
</p>

## Why it exists

I had a working laser printer and a phone, and getting one to talk to the other meant ads, accounts or an app that could not
use the cable. Printguin is the app I wanted: open the document, look at the sheet, press *Print*.

## Will it work with my printer?

I own one printer, so I can only vouch for that one. The rest follows public standards and is covered by automated tests, but
has not met real paper yet. If you try it, [tell me how it went](https://github.com/Alexprox7/Printguin/issues/new?template=printer_report.md):
even "it works" helps.

| Printer | Wi‑Fi / network | USB cable |
|---|---|---|
| Brother MFC‑L2700DW | **Tested**: printing, two-sided, scanning, photocopies | **Tested**: printing, through an OTG adapter |
| Other Brother mono lasers handled by [brlaser](https://github.com/Owl-Maintain/brlaser) | Should work | Should work |
| Printers with AirPrint, Mopria or IPP Everywhere (most sold in the last ten years) | Should work, colour included | Should work, if they offer IPP over USB |
| Office lasers that understand PCL 5 | Should work | Should work |
| Inkjets with none of the above | Not yet | Not yet |

Scanning works over the network with eSCL (AirScan) devices and with Brother's own protocol. If Printguin does not know how to talk
to a printer it says so and sends nothing, so you don't get forty pages of symbols.

## What it does

**Printing**

- PDF, Word (`.docx`), photos and text, from the app, from *Share*, or from the *Print* menu of any other app.
- A preview of the real sheet, margins included. Scale to the percent, or actual size.
- Choose pages, copies, two-sided, 2 or 4 pages per side, or a booklet to fold in half.
- Documents larger than your paper are split over several sheets to join.
- Contrast and a toner-saving mode.
- If paper or cable gives up halfway, it says why and resumes from the right page.

**Paperwork**

- Sign with your finger, write on the page, fill in PDF forms.
- Shipping labels: it finds them in the PDF, drops the rest of the page and puts several on each sheet.
- ID photos in the usual sizes, several per sheet.
- Save your favourite settings, and repeat a recent print with one tap.

**Scanning and photocopies**

- From the glass or the feeder to a PDF or images. Cards, photos and receipts are cropped and straightened; full pages get a white background.
- Scan and print in one go, also for both sides of a card on one page.
- Scans stay on the phone for as many days as you choose, or not at all.

It speaks English and Italian.

## Download

**[Printguin.apk](https://github.com/Alexprox7/Printguin/releases/latest/download/Printguin.apk)**: Android 8 or later, about 3 MB.
Android will ask you to allow installing apps from your browser: that is normal for apps from outside the Play Store.

## Help test it on Google Play

Printguin is on its way to Google Play. Before it can be published, Google wants at least 12 people to keep the test version for 14 days in
a row. If you have a phone with Android 8 or later, you can be one of them, even without a printer:

1. Open the [testers group](https://groups.google.com/g/opengamepad-testers/about), sign in with the Google account you use in the Play
   Store on that phone and tap *Join group*. It is named after my other app, OpenGamepad: if you joined it for that one, go to step 2. It
   only gives access to the tests: members cannot see each other or write to each other, and only I can see your address.
2. Open the [test page](https://play.google.com/apps/testing/io.github.alexprox7.printguin) with the same account, tap *Become a tester*
   and install the app. If it says the app is not available, check that the page is open with the account that joined the group; if it is,
   Google needs a few hours: try again later.
3. Use it, stay in the test for at least 14 days, and tell me your printer's model and what does not work: here in the
   [issues](https://github.com/Alexprox7/Printguin/issues), which are public, or at
   [alex.dimauro.work@gmail.com](mailto:alex.dimauro.work@gmail.com?subject=Printguin%20test).

Already using the version from GitHub? The two cannot be installed one over the other, and uninstalling deletes the scans kept in the app
and your settings. Save or share the scans you need first, then uninstall and install the Play version.

## Getting started

**Over Wi‑Fi.** Put phone and printer on the same network and open the app. The printer shows up by itself; one that is asleep can take
half a minute.

**With the cable.** Plug the printer's USB cable into the phone with a USB‑C (OTG) adapter and accept the request on the screen. If nothing
happens, some phones have an *OTG connection* switch in their settings: the app has a button that takes you there.

**From other apps.** Tap *Share* and choose Printguin, or use the app's own *Print* menu. For the latter, turn Printguin on once in
*Settings → Connected devices → Printing* (the names change a little between phones).

## Privacy

There is no server. Printguin connects to your printer and nothing else: no ads, no statistics, no account. The details are in the
[privacy policy](docs/PRIVACY.md), and since the code is here, you don't have to take my word for it.

## Support the project

Every feature is free and will stay free. If Printguin saved you a trip to the copy shop, you can offer me a coffee:

<p>
  <a href="https://ko-fi.com/alexprox7"><b>Ko‑fi</b></a> · <a href="https://buymeacoffee.com/alex_prox7"><b>Buy Me a Coffee</b></a>
</p>

A star on this page or a report about your printer is just as welcome.

## Build from source

You need JDK 17, the Android SDK 36, NDK 28.2.13676358 and CMake 3.22.1.

```
./gradlew testDebugUnitTest assembleDebug
sh native/tests/run.sh      # the Brother driver, on Linux or WSL
```

The APK ends up in `app/build/outputs/apk/debug/`, and the tests leave pictures of the screens in `app/build/schermate/`.

| Folder | What is inside |
|---|---|
| `app/src/main/java/…/print` | Page layout, printer languages (Brother, PWG Raster, URF, PCL), print jobs |
| `app/src/main/java/…/net`, `usb` | Finding printers and talking to them: IPP, port 9100, LPD, USB |
| `app/src/main/java/…/scan` | Scanning, cropping, page clean-up |
| `app/src/main/java/…/doc` | Opening documents, labels, forms, signatures |
| `app/src/main/java/…/ui` | The screens |
| `native` | The brlaser driver, unmodified, and the small layer that runs it on Android |

Comments in the code are in Italian. Issues and pull requests are welcome in either language.

## Credits

Printguin stands on [brlaser](https://github.com/Owl-Maintain/brlaser) by Peter De Wachter and contributors,
[PDF.js](https://mozilla.github.io/pdf.js/), [pdf-lib](https://pdf-lib.js.org/),
[Mammoth](https://github.com/mwilliamson/mammoth.js), the work on Brother scanners in brother-escl by Grzesiek Kolodziejczyk, and the
typefaces Zilla Slab and Atkinson Hyperlegible Next. The full list is in [NOTICE](NOTICE).

## Licence

[GNU AGPL 3.0 or later](LICENSE). You can use, study, change and share it; if you distribute a modified version, share its code under the
same licence and keep the credit to the original author ([NOTICE](NOTICE)). The name Printguin, the penguin logo and the images are
not part of the licence: [give your version its own](BRANDING.md).

Printguin is an independent project, not affiliated with Brother or any other manufacturer. Product names belong to their owners and are
only used to say what works with what.
