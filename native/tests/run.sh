#!/bin/sh
# Compila il driver su Linux (anche WSL) con i controlli di memoria attivi e lo prova senza stampante.
# DRIVER=<file> prova invece un driver già compilato, per esempio quello Android x86_64 statico.
set -e
cd "$(dirname "$0")/.."
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
cxx="${CXX:-g++} -std=c++11 -O1 -g -Wall -fsanitize=address,undefined -fno-sanitize-recover=all -Iraster -Ibrlaser/src"
b=brlaser/src
$cxx -o "$out/driver" $b/main.cc $b/job.cc $b/line.cc $b/debug.cc raster/raster.cc &
# brdecode serve solo ai test e chiama fwrite(NULL, 1, 0) sulle righe bianche: innocuo, ma UBSan si fermerebbe.
$cxx -fno-sanitize=undefined -o "$out/brdecode" $b/brdecode.cc &
$cxx -o "$out/t_line" brlaser/test/test_line.cc $b/line.cc &
$cxx -o "$out/t_block" brlaser/test/test_block.cc &
$cxx -o "$out/t_job" brlaser/test/test_job.cc $b/job.cc $b/line.cc &
wait
for t in t_line t_block t_job; do "$out/$t"; done
python3 tests/roundtrip.py "${DRIVER:-$out/driver}" "$out/brdecode"
