<p align="center">
  <img src="docs/images/it/promo-hero.jpg" width="100%" alt="Un telefono con Printguin, una stampante con un foglio appena uscito e un piccolo pinguino origami. Stampa dal telefono. Tutto qui.">
</p>

<h1 align="center">Printguin</h1>

<p align="center">
  Stampa, scansiona e fotocopia dal telefono Android, con il Wi‑Fi o con il cavo USB.<br>
  Gratis, open source, senza pubblicità, senza account e senza bisogno di internet.
</p>

<p align="center">
  <a href="https://github.com/Alexprox7/Printguin/releases/latest/download/Printguin.apk"><img src="docs/images/it/get-android.svg" height="54" alt="Scarica l'app per Android"></a>
</p>

<p align="center">
  <a href="#funziona-con-la-mia-stampante"><b>Funziona con la mia stampante?</b></a> ·
  <a href="#aiutami-a-provarla-su-google-play"><b>Provala su Google Play</b></a> ·
  <a href="#per-cominciare">Per cominciare</a> ·
  <a href="#sostieni-il-progetto">Sostieni</a> ·
  <a href="README.md">English</a> ·
  <a href="docs/PRIVACY.md#italiano">Privacy</a> ·
  <a href="CONTRIBUTING.md">Contribuire</a>
</p>

<p align="center">
  <img src="docs/images/it/promo-preview.jpg" width="32%" alt="L'anteprima di un contratto firmato sul telefono. Vedi il foglio prima di stampare.">
  <img src="docs/images/it/promo-cable.jpg" width="32%" alt="Un telefono collegato alla stampante con un cavo USB. Niente Wi-Fi? Basta il cavo.">
  <img src="docs/images/it/promo-labels.jpg" width="32%" alt="Un foglio con quattro etichette di spedizione. Quattro etichette, un foglio.">
</p>
<p align="center">
  <img src="docs/images/it/promo-card.jpg" width="32%" alt="Fronte e retro di una tessera accanto alla schermata Fotocopia. Fronte e retro di una tessera, una pagina.">
  <img src="docs/images/it/promo-poster.jpg" width="32%" alt="Una locandina composta da quattro fogli. Manifesti grandi, fogli normali.">
  <img src="docs/images/it/promo-photo.jpg" width="32%" alt="La schermata Foto tessera, con un pinguino di carta in posa. Foto tessera, della misura giusta.">
</p>

## Perché esiste

Avevo una stampante laser che funzionava e un telefono, e per farli parlare servivano pubblicità, account o un'app che non sapeva usare
il cavo. Printguin è l'app che volevo: apri il documento, guardi il foglio, premi *Stampa*.

## Funziona con la mia stampante?

Ho una sola stampante, quindi garantisco solo per quella. Il resto segue standard pubblici ed è coperto da prove automatiche, ma non ha
ancora visto la carta vera. Se la provi, [raccontami com'è andata](https://github.com/Alexprox7/Printguin/issues/new?template=printer_report.md):
anche un semplice «funziona» è utile.

| Stampante | Wi‑Fi / rete | Cavo USB |
|---|---|---|
| Brother MFC‑L2700DW | **Provata**: stampa, fronte e retro, scansione, fotocopie | **Provata**: stampa, con un adattatore OTG |
| Altre laser Brother in bianco e nero gestite da [brlaser](https://github.com/Owl-Maintain/brlaser) | Dovrebbe funzionare | Dovrebbe funzionare |
| Stampanti con AirPrint, Mopria o IPP Everywhere (quasi tutte quelle degli ultimi dieci anni) | Dovrebbe funzionare, anche a colori | Dovrebbe funzionare, se offrono IPP su USB |
| Laser da ufficio che capiscono il PCL 5 | Dovrebbe funzionare | Dovrebbe funzionare |
| Stampanti a getto senza nessuno di questi standard | Non ancora | Non ancora |

La scansione funziona in rete con gli apparecchi eSCL (AirScan) e con il protocollo di Brother. Se Printguin non sa parlare con una
stampante lo dice e non invia niente: nessuna risma di fogli pieni di simboli.

## Cosa fa

**Stampa**

- PDF, Word (`.docx`), foto e testo, dall'app, da *Condividi* o dal menu *Stampa* di qualunque altra app.
- Anteprima del foglio vero, margini compresi. Scala al singolo percento, o dimensioni effettive.
- Scelta delle pagine, copie, fronte e retro, 2 o 4 pagine per facciata, opuscolo da piegare a metà.
- I documenti più grandi della tua carta si dividono su più fogli da unire.
- Contrasto e risparmio di toner.
- Se a metà finisce la carta o si stacca il cavo, dice perché e riprende dalla pagina giusta.

**Scartoffie**

- Firma con il dito, scrivi sulla pagina, compila i moduli PDF.
- Etichette di spedizione: le trova nel PDF, toglie il resto della pagina e ne mette più di una per foglio.
- Foto tessera nelle misure più comuni, più copie per foglio.
- Salva le impostazioni preferite e ripeti una stampa recente con un tocco.

**Scansioni e fotocopie**

- Dal vetro o dall'alimentatore a un PDF o a immagini. Tessere, foto e scontrini vengono ritagliati e raddrizzati, le pagine intere hanno lo sfondo bianco.
- Scansione e stampa in un colpo solo, anche per le due facce di una tessera su una pagina.
- Le scansioni restano sul telefono per i giorni che decidi tu, o per niente.

Parla italiano e inglese.

## Scaricare

**[Printguin.apk](https://github.com/Alexprox7/Printguin/releases/latest/download/Printguin.apk)**: Android 8 o successivo, circa 3 MB.
Android chiede di permettere l'installazione di app dal browser: è normale per le app fuori dal Play Store.

## Aiutami a provarla su Google Play

Printguin sta per arrivare su Google Play. Prima della pubblicazione Google chiede che almeno 12 persone tengano la versione di prova per 14
giorni di fila. Se hai un telefono con Android 8 o successivo puoi essere una di loro, anche senza stampante:

1. Apri il [gruppo dei tester](https://groups.google.com/g/opengamepad-testers/about), accedi con l'account Google che usi nel Play Store di
   quel telefono e tocca *Iscriviti al gruppo*. Porta il nome dell'altra mia app, OpenGamepad: se sei già iscritto per quella, passa al
   punto 2. Serve solo per entrare nelle prove: i membri non si vedono e non si scrivono tra loro, e il tuo indirizzo lo vedo solo io.
2. Apri la [pagina della prova](https://play.google.com/apps/testing/io.github.alexprox7.printguin) con lo stesso account, tocca *Diventa un
   tester* e installa l'app. Se dice che l'app non è disponibile, controlla che la pagina sia aperta con l'account iscritto al gruppo; se lo
   è, a Google serve qualche ora: riprova più tardi.
3. Usala, resta nella prova per almeno 14 giorni e dimmi il modello della tua stampante e che cosa non funziona: qui nelle
   [issue](https://github.com/Alexprox7/Printguin/issues), che sono pubbliche, oppure a
   [alex.dimauro.work@gmail.com](mailto:alex.dimauro.work@gmail.com?subject=Prova%20di%20Printguin).

Usi già la versione di GitHub? Le due non si installano una sopra l'altra, e disinstallando si perdono le scansioni conservate nell'app e le
impostazioni. Prima salva o condividi le scansioni che ti servono, poi disinstalla e installa la versione di Play.

## Per cominciare

**Con il Wi‑Fi.** Metti telefono e stampante sulla stessa rete e apri l'app. La stampante compare da sola; se sta dormendo può volerci
mezzo minuto.

**Con il cavo.** Collega il cavo USB della stampante al telefono con un adattatore USB‑C (OTG) e accetta la richiesta sullo schermo. Se non
succede niente, alcuni telefoni hanno un interruttore *Connessione OTG* nelle impostazioni: l'app ha un pulsante che ti ci porta.

**Dalle altre app.** Tocca *Condividi* e scegli Printguin, oppure usa il menu *Stampa* dell'app in cui ti trovi. Per il menu Stampa,
attiva Printguin una volta in *Impostazioni → Dispositivi connessi → Stampa* (i nomi cambiano un po' da telefono a telefono).

## Privacy

Non c'è nessun server. Printguin si collega alla tua stampante e a nient'altro: niente pubblicità, statistiche o account. I dettagli
sono nell'[informativa](docs/PRIVACY.md#italiano) e, visto che il codice è qui, non devi fidarti sulla parola.

## Sostieni il progetto

Tutte le funzioni sono gratis e lo resteranno. Se Printguin ti ha risparmiato un giro in copisteria, puoi offrirmi un caffè:

<p>
  <a href="https://ko-fi.com/alexprox7"><b>Ko‑fi</b></a> · <a href="https://buymeacoffee.com/alex_prox7"><b>Buy Me a Coffee</b></a>
</p>

Una stella a questa pagina o due righe sulla tua stampante valgono altrettanto.

## Compilare

Servono JDK 17, Android SDK 36, NDK 28.2.13676358 e CMake 3.22.1.

```
./gradlew testDebugUnitTest assembleDebug
sh native/tests/run.sh      # il driver Brother, su Linux o WSL
```

L'APK finisce in `app/build/outputs/apk/debug/` e le prove lasciano le immagini delle schermate in `app/build/schermate/`.
La descrizione delle cartelle è nel [README inglese](README.md#build-from-source).

## Crediti

Printguin si regge su [brlaser](https://github.com/Owl-Maintain/brlaser) di Peter De Wachter e collaboratori,
[PDF.js](https://mozilla.github.io/pdf.js/), [pdf-lib](https://pdf-lib.js.org/),
[Mammoth](https://github.com/mwilliamson/mammoth.js), il lavoro sugli scanner Brother di brother-escl di Grzesiek Kolodziejczyk e i
caratteri Zilla Slab e Atkinson Hyperlegible Next. L'elenco completo è in [NOTICE](NOTICE).

## Licenza

[GNU AGPL 3.0 o successive](LICENSE). Puoi usarla, studiarla, modificarla e condividerla; se distribuisci una versione modificata, pubblicane
il codice con la stessa licenza e conserva la citazione dell'autore originale ([NOTICE](NOTICE)). Il nome Printguin, il logo del pinguino e le
immagini non fanno parte della licenza: [dai alla tua versione i suoi](BRANDING.md#italiano).

Printguin è un progetto indipendente, non affiliato a Brother né ad altri produttori. I nomi dei prodotti appartengono ai rispettivi
proprietari e servono solo a dire cosa funziona con cosa.
