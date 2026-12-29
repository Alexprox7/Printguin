// SPDX-License-Identifier: AGPL-3.0-or-later
// Le sole tre funzioni di CUPS usate da brlaser. Formato: https://www.cups.org/doc/spec-raster.html
#ifndef RASTER_CUPS_RASTER_H
#define RASTER_CUPS_RASTER_H

#include <stdint.h>

enum cups_mode_t { CUPS_RASTER_READ = 0 };
struct cups_raster_t;

struct cups_page_header2_t {
  char MediaClass[64], MediaColor[64], MediaType[64], OutputType[64];
  uint32_t AdvanceDistance, AdvanceMedia, Collate, CutMedia, Duplex;
  uint32_t HWResolution[2], ImagingBoundingBox[4];
  uint32_t InsertSheet, Jog, LeadingEdge, Margins[2], ManualFeed, MediaPosition, MediaWeight;
  uint32_t MirrorPrint, NegativePrint, NumCopies, Orientation, OutputFaceUp, PageSize[2];
  uint32_t Separations, TraySwitch, Tumble;
  uint32_t cupsWidth, cupsHeight, cupsMediaType, cupsBitsPerColor, cupsBitsPerPixel, cupsBytesPerLine;
  uint32_t cupsColorOrder, cupsColorSpace, cupsCompression, cupsRowCount, cupsRowFeed, cupsRowStep;
  uint32_t cupsNumColors;
  float cupsBorderlessScalingFactor, cupsPageSize[2], cupsImagingBBox[4];
  uint32_t cupsInteger[16];
  float cupsReal[16];
  char cupsString[16][64], cupsMarkerType[64], cupsRenderingIntent[64], cupsPageSizeName[64];
};
static_assert(sizeof(cups_page_header2_t) == 1796, "formato CUPS raster v2/v3");

cups_raster_t *cupsRasterOpen(int fd, cups_mode_t mode);
unsigned cupsRasterReadHeader2(cups_raster_t *r, cups_page_header2_t *h);  // 0 = fine del lavoro
unsigned cupsRasterReadPixels(cups_raster_t *r, unsigned char *p, unsigned len);

#endif
