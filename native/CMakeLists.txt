cmake_minimum_required(VERSION 3.22)
project(drivers CXX)

# Il driver e' un programma a se': se si blocca, l'app resta in piedi. Ha un nome da libreria perche'
# da Android 10 si possono eseguire solo i file che il sistema estrae da lib/<abi>/lib*.so.
add_executable(brlaser
  brlaser/src/main.cc brlaser/src/job.cc brlaser/src/line.cc brlaser/src/debug.cc raster/raster.cc)
target_compile_features(brlaser PRIVATE cxx_std_11)
target_include_directories(brlaser PRIVATE raster)
target_compile_options(brlaser PRIVATE -UNDEBUG -fstack-protector-strong -D_FORTIFY_SOURCE=2)  # brlaser conta sugli assert
set_target_properties(brlaser PROPERTIES
  OUTPUT_NAME libbrlaser.so RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
