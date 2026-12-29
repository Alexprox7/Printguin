// SPDX-License-Identifier: AGPL-3.0-or-later
// Lettore CUPS raster v3, little-endian e non compresso: l'unico formato che l'app produce.
//
// brlaser, davanti a dati tronchi, chiude la pagina e termina con successo. Qui invece un lavoro
// incompleto ferma il programma con un errore: l'app spedisce alla stampante solo i lavori riusciti.
#include <cups/raster.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

struct cups_raster_t { int fd; };

namespace {

[[noreturn]] void fail(const char *why) {
  fprintf(stderr, "ERROR: raster: %s\n", why);
  _exit(2);  // non exit(): lascerebbe uscire i dati parziali rimasti in stdout
}

size_t read_full(int fd, void *buf, size_t len) {
  size_t done = 0;
  while (done < len) {
    ssize_t n = read(fd, static_cast<char *>(buf) + done, len - done);
    if (n < 0 && errno == EINTR) continue;
    if (n < 0) fail("lettura non riuscita");
    if (n == 0) break;
    done += n;
  }
  return done;
}

}  // namespace

cups_raster_t *cupsRasterOpen(int fd, cups_mode_t) {
  static cups_raster_t raster;
  char sync[4];
  if (read_full(fd, sync, 4) != 4 || memcmp(sync, "3SaR", 4) != 0) fail("formato non riconosciuto");
  raster.fd = fd;
  return &raster;
}

unsigned cupsRasterReadHeader2(cups_raster_t *r, cups_page_header2_t *h) {
  static bool any_page = false;  // un lavoro senza pagine e' un errore, per brlaser invece e' riuscito
  size_t n = read_full(r->fd, h, sizeof *h);
  if (n == 0 && any_page) return 0;
  if (n != sizeof *h) fail(n ? "intestazione incompleta" : "nessuna pagina");
  any_page = true;
  uint64_t row_bits = static_cast<uint64_t>(h->cupsWidth) * h->cupsBitsPerPixel;
  if (row_bits == 0 || h->cupsHeight == 0 || h->cupsBytesPerLine < (row_bits + 7) / 8) fail("misure della pagina non valide");
  h->MediaType[63] = h->cupsPageSizeName[63] = 0;  // usati da brlaser come stringhe C
  return 1;
}

unsigned cupsRasterReadPixels(cups_raster_t *r, unsigned char *p, unsigned len) {
  if (read_full(r->fd, p, len) != len) fail("pagina incompleta");
  return len;
}
