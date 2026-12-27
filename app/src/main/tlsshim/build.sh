#!/bin/sh
# Rebuilds ../jniLibs/{armeabi-v7a,x86}/libs.so from tlsshim.c without the NDK:
# any clang with the ARM and x86 backends plus ld.lld.
# usage: build.sh [path-to-ld.lld]
set -e
cd "$(dirname "$0")"
LLD="${1:-ld.lld}"
T=$(mktemp -d)
# Stub libc.so/libdl.so, only so the shim records them as DT_NEEDED.
printf 'void dlopen(void){}\nvoid dlsym(void){}\n' > "$T/dl.c"
printf 'void pthread_once(void){}\nvoid *realloc(void *p, unsigned n){return 0;}\nvoid free(void *p){}\n' > "$T/c.c"
build() { # abi, clang flags
  abi="$1"; shift
  for x in dl c; do
    clang "$@" -fPIC -w -c "$T/$x.c" -o "$T/$x.o"
    "$LLD" -shared -soname lib$x.so -o "$T/lib$x.so" "$T/$x.o"
  done
  clang "$@" -fPIC -O2 -ffreestanding -fno-stack-protector -fvisibility=hidden -Wall \
    -c tlsshim.c -o "$T/tlsshim.o"
  mkdir -p "../jniLibs/$abi"
  "$LLD" -shared -soname libs.so --hash-style=sysv -z noexecstack -z max-page-size=4096 \
    --build-id=none -o "../jniLibs/$abi/libs.so" "$T/tlsshim.o" "$T/libc.so" "$T/libdl.so"
}
build armeabi-v7a --target=armv7a-linux-androideabi -march=armv7-a -mthumb -mfloat-abi=softfp
build x86 --target=i686-linux-android -march=i686 -mstackrealign
rm -rf "$T"
