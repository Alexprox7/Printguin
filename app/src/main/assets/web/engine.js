// SPDX-License-Identifier: AGPL-3.0-or-later
/* Lavori sui documenti che Android non sa fare da solo. Ogni file sta in doc/N; l'esito torna all'app con Host. */
'use strict';
pdfjsLib.GlobalWorkerOptions.workerSrc = 'pdf.worker.min.js';
const MAX_LABEL_PAGES = 60;
const read = async i => new Uint8Array(await (await fetch('doc/' + i)).arrayBuffer());
// isEvalSupported: false chiude una falla nota di questa versione di PDF.js con i font malevoli.
const open = bytes => pdfjsLib.getDocument({ data: bytes.slice(), isEvalSupported: false, enableXfa: false }).promise;

function send(bytes) {
  for (let i = 0; i < bytes.length; i += 393216) {
    let s = ''; const part = bytes.subarray(i, i + 393216);
    for (let k = 0; k < part.length; k += 8192) s += String.fromCharCode.apply(null, part.subarray(k, k + 8192));
    Host.part(btoa(s));
  }
}

const jobs = {
  /** Toglie tutto tranne le etichette e ne mette quante ci stanno su ogni foglio. light: inchiostro da 0 a 1, i codici restano pieni. */
  async labels({ files, paper, light, areas }) {
    const done = [], used = []; let seen = 0;
    for (let f = 0; f < files; f++) {
      const bytes = await read(f), pdf = await open(bytes), pages = [];
      for (let n = 1; n <= pdf.numPages; n++) {
        if (++seen > MAX_LABEL_PAGES) throw new Error('troppe pagine');
        const page = await pdf.getPage(n), r = await LabelDetect.analyzePage(page), vp1 = page.getViewport({ scale: 1 });
        const keeps = areas ? [areas[seen - 1]].filter(Boolean) : r.keeps; used.push(keeps[0] ? { x: keeps[0].x, y: keeps[0].y, w: keeps[0].w, h: keeps[0].h } : null);
        const mx = 2.5 / r.sizeMm.w, my = 2.5 / r.sizeMm.h;     // i codici hanno bisogno di bianco pulito attorno
        pages.push({ include: keeps.length > 0, keeps, whites: [], vp1, codes: r.codes.map(c => ({ x: c.x - mx, y: c.y - my, w: c.w + 2 * mx, h: c.h + 2 * my })) });
        page.cleanup();
      }
      await pdf.destroy();
      if (!pages.some(p => p.include)) continue;
      done.push({ bytes: await LabelExport.buildPdf(bytes, pages, { level: light, protect: i => pages[i].codes }), pages: pages.filter(p => p.include) });
    }
    if (!done.length) return { labels: 0, areas: used };
    const r = await LabelLayout.compose(done, paper, true);
    send(r.bytes);
    return { labels: r.labels, sheets: r.sheets, areas: used };
  },

  /** Caselle compilabili, nell'ordine delle pagine. */
  async fields() {
    const bytes = await read(0);
    const lib = await PDFLib.PDFDocument.load(bytes, { ignoreEncryption: true, updateMetadata: false });
    if (lib.isEncrypted) return { fields: [] };
    const pdf = await open(bytes), out = new Map();
    for (let n = 1; n <= pdf.numPages && out.size < 300; n++) {
      for (const a of await (await pdf.getPage(n)).getAnnotations()) {
        if (a.subtype !== 'Widget' || !a.fieldName || a.readOnly || a.hidden || a.password || a.pushButton || a.fieldType === 'Sig') continue;
        if (out.has(a.fieldName)) continue;
        const type = a.radioButton ? 'choice' : a.checkBox ? 'check' : a.fieldType === 'Ch' ? 'choice' : a.fieldType === 'Tx' ? 'text' : null;
        if (!type) continue;
        let options = [], value = Array.isArray(a.fieldValue) ? a.fieldValue[0] || '' : a.fieldValue || '';
        try {
          const f = lib.getForm().getField(a.fieldName);
          if (type === 'choice') { options = f.getOptions(); value = [].concat(f.getSelected() || [])[0] || ''; }
          if (type === 'check') value = f.isChecked() ? 'true' : '';
        } catch (e) { continue; }                                  // un campo che non sapremmo riempire non si propone
        out.set(a.fieldName, { name: a.fieldName, label: a.alternativeText || a.fieldName.split('.').pop().replace(/\[\d+\]$/, '').replace(/[_]+/g, ' '), type, options, value: String(value), page: n - 1, multiline: !!a.multiLine });
      }
    }
    await pdf.destroy();
    return { fields: [...out.values()] };
  },

  /** Restituisce una copia compilata, con i valori fissati sulla pagina. L'originale non cambia. */
  async fill({ values }) {
    const doc = await PDFLib.PDFDocument.load(await read(0), { updateMetadata: false }), form = doc.getForm();
    for (const [name, v] of Object.entries(values)) {
      const f = form.getField(name);
      if (f instanceof PDFLib.PDFTextField) { const max = f.getMaxLength(); f.setText(max === undefined ? v : v.slice(0, max)); }
      else if (f instanceof PDFLib.PDFCheckBox) { if (v) f.check(); else f.uncheck(); }
      else if (v) f.select(v); else f.clear();
    }
    form.updateFieldAppearances();
    try { form.flatten(); } catch (e) { /* alcuni moduli non si possono appiattire: i valori si vedono lo stesso */ }
    send(await doc.save({ updateFieldAppearances: false }));
    return {};
  },

  /** Mette il documento Word nella pagina: poi la stampa in PDF l'app. */
  async word() {
    const r = await mammoth.convertToHtml({ arrayBuffer: (await read(0)).buffer }, { styleMap: ["p[style-name='Title'] => h1:fresh", "p[style-name='Subtitle'] => h2:fresh"] });
    document.body.innerHTML = r.value;
    await Promise.all([...document.images].map(i => i.decode().catch(() => 0)));
    return { empty: !r.value };
  },
};

window.run = (job, args) => { jobs[job](args).then(r => Host.done(JSON.stringify(r)), e => Host.fail(String(e && e.message || e))); };
Host.ready();
