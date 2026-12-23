#!/bin/bash
# Local build with the open QNX 6.5 ARMv7 toolchain image (luka-dev/qnx65-armv7-toolchain,
# tag 8.5).
#
#   ./build_local.sh            build everything and assemble dist/sdcard
#   ./build_local.sh hook       only libgal_hook.so + libdmdt_flush.so
#   ./build_local.sh player     only stream-player (builds ffmpeg-mini on first use)
#   ./build_local.sh java       all host-built Java patch jars (host JDK 8 or newer)
#   ./build_local.sh quick      as the first, without the Java checks: for a
#                               card to try in the car; run the full build
#                               before committing
#
# The Java checks are skipped when nothing they read changed since they last
# passed (build/java-tests.ok); FORCE_TESTS=1 runs them anyway.
#
# Output: dist/sdcard/ (copy its CONTENTS to the SD card root) and a release zip in dist/.
set -euo pipefail
IMG=${QNX_IMAGE:-qnx65-armv7-toolchain:8.5}
ROOT="$(cd "$(dirname "$0")" && pwd)"
WHAT=${1:-all}
# RELEASE_VERSION first: a release build is usually made before its tag
# exists, and beta17 shipped a hook that called itself beta16-dirty.
BUILD_ID=${RELEASE_VERSION:-$(git -C "$ROOT" describe --always --dirty 2>/dev/null || echo local)}
# Packaging needs no compiler, so only the build steps require the image. Docker
# Desktop's inspect call has failed transiently here while the image was present,
# so fall back to the image list before giving up.
need_image() {
  # Saved to, or loaded from, the shared image folder (tools/docker_image.sh),
  # so another Mac account does not rebuild it.
  sh "$ROOT/tools/docker_image.sh" "$IMG" && return 0
  echo "ERROR: docker image $IMG not found; build it first (qnx-run.sh build 8.5)"; exit 1
}
run() { docker run --rm --platform=linux/amd64 -v "$ROOT":/work -w /work -e BUILD_ID="$BUILD_ID" "$IMG" bash -c "$1"; }
ENVSETUP='export PATH=/opt/qnx650/host/linux/x86/usr/bin:$PATH QNX_HOST=/opt/qnx650/host/linux/x86 QNX_TARGET=/opt/qnx650/target/qnx6; P=arm-unknown-nto-qnx6.5.0eabi'
mkdir -p "$ROOT/build"

build_hook() {
  need_image
  run "$ENVSETUP"'
    set -e
    # --exclude-libs,ALL keeps libgcc helpers (_Unwind_*, __aeabi_*) out of the dynamic
    # symbol table: a preloaded library must not interpose those over gal'"'"'s own.
    $P-gcc -O2 -Wall -Wextra -shared -fPIC -I./src -DGAL_HOOK_BUILD="\"$BUILD_ID\"" \
        ./src/*.c -Wl,--exclude-libs,ALL -lsocket -o build/libgal_hook.so
    $P-gcc -O2 -Wall -shared -fPIC dmdt_flush/dmdt_flush.c -Wl,--exclude-libs,ALL -o build/libdmdt_flush.so
    $P-strip --strip-debug build/libgal_hook.so build/libdmdt_flush.so
    echo "--- exported symbols that are not ours (must be empty):"
    # NvMediaVideoMixerRender: on purpose, src/screen_luma.c reads the centre
    # screen picture on its way from libnvss_video to the display.
    bad=$($P-nm -D --defined-only build/libgal_hook.so | awk "{print \$3}" | \
          grep -Ev "^(_ZN|gal_hook_|fc_|vc_|hook_fix_enabled|NvMediaVideoMixerRender$|_init|_fini|__bss|_edata|_end|__end__|_bss_end__|__bss_start__|__bss_end__|__data_start|__exidx_start|__exidx_end|_btext|_stack)" || true)
    echo "$bad"
    [ -z "$bad" ] || { echo "REJECTED: unexpected exports"; exit 1; }
    n=$($P-nm build/libgal_hook.so | grep -ci emutls || true)
    [ "$n" = "0" ] || { echo "REJECTED: emutls symbols present"; exit 1; }
    # The hook'"'"'s map of the centre screen (src/screen_luma.c) with stand-ins
    # for libnvmedia, on the container'"'"'s own compiler: the hook keeps the
    # picture'"'"'s address in 32 bits as the unit does, and Linux can put the
    # test'"'"'s picture below 4 GB (this Mac cannot).
    ( PATH=/usr/bin:/bin; gcc -std=gnu99 -O1 -Wall -Wextra -I./src tests/screen_luma_test.c -o /tmp/screen_luma_test -ldl &&
      cd /tmp && ./screen_luma_test > /tmp/screen_luma_test.log ) ||
      { cat /tmp/screen_luma_test.log 2>/dev/null; echo "REJECTED: tests/screen_luma_test.c failed"; exit 1; }
    $P-readelf -d build/libgal_hook.so | grep NEEDED
    # CarPlay: one library for dio_manager'"'"'s single LD_PRELOAD entry --
    # harman-f'"'"'s cluster-stream hook, unmodified and with its own build flags,
    # plus the launcher that starts carplay_cluster.sh.
    A=thirdparty/mhi2_altscreen_carplay
    $P-gcc -shared -fPIC -mfloat-abi=softfp -O2 -std=gnu99 -Wall -Wextra -I$A/include \
        $A/libaltscreen111_gen2.c $A/src/alt111_profile.c $A/src/alt111_control.c \
        $A/src/alt111_video.c $A/src/alt111_resync.c carplay/carplay_launcher.c \
        -Wl,-soname,libcarplay_cluster.so -lsocket -o build/libcarplay_cluster.so
    $P-strip --strip-debug build/libcarplay_cluster.so
    # CarPlay cover art (CLUSTERMAP_CARPLAY_COVER): a program of its own.
    sh carplay/cover/build.sh $P-gcc build/carplay_cover
    $P-strip -s build/carplay_cover
    $P-gcc -O2 -Wall -Wextra -I./src tools/profile_check.c src/profile_table.c -o build/profile_check
    $P-strip -s build/profile_check
    # The hardware decoder check (green menu, ClusterMapSupport).
    $P-gcc -O1 -Wall -Wextra tools/nvprobe/nvprobe.c -o build/nvprobe
    $P-strip -s build/nvprobe
  '
}

build_player() {
  need_image
  run "$ENVSETUP"'
    set -e
    FF=/work/build/ffmpeg-mini; V=6.1.5
    SHA=b8c8e926b948c14df1264cd0beac1c773df9170ac9cac97bdf1275cd3d385902
    # FFmpeg with its hand-written NEON routines for the Tegra 3 (Cortex-A9).
    # The QNX kernel of these units stops a NEON load or store of 16, 32 or 64
    # bits at an address that is not a multiple of its size (v1.2.2 crashed in
    # the h264 horizontal loop filter). So:
    #   tools/ffmpeg_qnx_aligned.sh leaves out the routines that do that,
    #   tools/qnx_cc.sh gives NEON to the assembly files only (C stays VFPv3),
    #   FFmpeg and the compiler make no misaligned access in C either,
    #   tools/neon_audit.py checks every NEON load and store in the result.
    # Found and car-tested by the Skoda fork of AMDFX60. The stamp makes a
    # cached build with other settings be made again from the same source.
    FFCONF=neon-asm-aligned-2
    if [ ! -f $FF/libavcodec/libavcodec.a ] || [ "$(cat $FF/.mibcm-ffconf 2>/dev/null)" != "$FFCONF" ]; then
      if [ ! -f $FF/configure ]; then
        cd /work/build
        [ -f ffmpeg-$V.tar.gz ] || curl -fL --retry 3 -o ffmpeg-$V.tar.gz https://ffmpeg.org/releases/ffmpeg-$V.tar.gz
        echo "$SHA  ffmpeg-$V.tar.gz" | sha256sum -c -
        mkdir -p $FF && tar xf ffmpeg-$V.tar.gz -C $FF --strip-components=1
      else
        (cd $FF && make distclean >/dev/null 2>&1 || true)
      fi
      cd $FF
      cp /work/tools/qnx_cc.sh $FF/qnx_cc.sh && chmod 755 $FF/qnx_cc.sh
      sh /work/tools/ffmpeg_qnx_aligned.sh $FF
      ./configure --cc=$FF/qnx_cc.sh --as=$FF/qnx_cc.sh --ar=$P-ar --ld=$P-gcc --nm=$P-nm --ranlib=$P-ranlib --strip=$P-strip \
        --arch=arm --cpu=cortex-a9 --target-os=qnx --enable-neon --disable-fast-unaligned --disable-debug --enable-cross-compile \
        --extra-cflags="-D_QNX_SOURCE -mfloat-abi=softfp -mfpu=vfpv3-d16 -mno-unaligned-access" \
        --extra-libs=-lsocket --disable-doc --disable-programs --disable-avdevice --disable-swresample \
        --disable-swscale --disable-postproc --disable-avfilter --disable-everything \
        --enable-decoder=h264 --enable-parser=h264
      grep -q "HAVE_NEON 1" config.h || { echo "REJECTED: FFmpeg configured without NEON"; exit 1; }
      grep -q "HAVE_FAST_UNALIGNED 0" config.h || { echo "REJECTED: FFmpeg configured with fast unaligned access"; exit 1; }
      make -j"$(nproc)"
      echo "$FFCONF" > $FF/.mibcm-ffconf
    fi
    # No object may refer to a NEON routine that was left out.
    LEFT="ff_h264_h_loop_filter_luma_neon|ff_h264_h_loop_filter_chroma_neon|ff_h264_h_loop_filter_chroma422_neon|h_loop_filter_chroma420|ff_put_h264_chroma_mc[24]_neon|ff_avg_h264_chroma_mc[24]_neon|ff_pred8x8_plane_neon"
    refs=$(find $FF/libavcodec $FF/libavutil $FF/libavformat -name "*.o" | while read o; do $P-objdump -r $o 2>/dev/null | grep -E "$LEFT" | sed "s|^|$o: |"; done)
    [ -z "$refs" ] || { echo "REJECTED: a misaligned NEON routine is still referenced:"; echo "$refs"; exit 1; }
    # The same search must find a routine that is kept, or it proves nothing.
    kept=$($P-objdump -r $FF/libavcodec/arm/h264dsp_init_arm.o | grep -c ff_h264_v_loop_filter_luma_neon || true)
    [ "$kept" -gt 0 ] || { echo "REJECTED: the NEON reference check finds no kept routine either"; exit 1; }
    cd /work/player
    $P-g++ -O2 -Wall -DNDEBUG -I$FF -I. opengl_gpu.cc -c -o /work/build/opengl_gpu.o
    $P-g++ /work/build/opengl_gpu.o \
        -Wl,--start-group $FF/libavformat/libavformat.a $FF/libavcodec/libavcodec.a $FF/libavutil/libavutil.a -Wl,--end-group \
        -static-libstdc++ -static-libgcc -lEGL -lGLESv2 -lsocket -lm -o /work/build/stream-player
    $P-objdump -d /work/build/stream-player > /work/build/stream-player.dis
    $P-strip -s /work/build/stream-player
    $P-readelf -d /work/build/stream-player | grep NEEDED
  '
  # Every NEON load and store in the linked player, checked on this machine.
  if ! python3 "$ROOT/tools/neon_audit.py" "$ROOT/build/stream-player.dis" "$ROOT/tools/neon_audit.allow" > "$ROOT/build/neon_audit.txt"; then
    cat "$ROOT/build/neon_audit.txt"
    echo "REJECTED: a NEON access that was not checked (list above)"; exit 1
  fi
  tail -1 "$ROOT/build/neon_audit.txt"
}

# One checksum over everything the Java checks read: the Java sources and
# stubs, the checks and their fakes, the green menu and its switch list (the
# key checks read them), StripFrames, this script and the JDK.
java_test_inputs() {
  ( cd "$ROOT" && {
      { find java greenmenu tests -type f ! -name '*.class' \
          \( -path 'java/*' -o -path 'greenmenu/*' -o -path 'tests/*_fakes/*' \
             -o -name '*_logic_test.sh' -o -name 'rgd_bridge_test.sh' \) -print
        printf '%s\n' scripts/menu_switch.sh tools/StripFrames.java build_local.sh
      } | LC_ALL=C sort | tr '\n' '\0' | xargs -0 shasum
      java -version 2>&1
    } ) | shasum | cut -d' ' -f1
}

build_java() {
  ASM_JAR=${ASM_JAR:-}
  if [ -z "$ASM_JAR" ]; then
    for _asm_candidate in /usr/share/java/asm.jar /usr/share/java/asm-all.jar /opt/gradle/lib/asm*.jar /usr/share/gradle/lib/asm*.jar; do
      for f in $_asm_candidate; do [ -f "$f" ] && ASM_JAR=$f && break 2; done
    done
  fi
  if [ -z "$ASM_JAR" ]; then
    # The newest one: StripFrames needs ASM 9 or later, and a Gradle cache
    # can hold an old asm-6.0.jar beside a new one.
    ASM_JAR=$(for f in /usr/local/*/candidates/*/*/lib/asm-[0-9]*.jar /usr/share/java/asm-[0-9]*.jar /opt/*/lib/asm-[0-9]*.jar "$HOME"/.gradle/caches/modules-2/files-2.1/org.ow2.asm/asm/*/*/asm-[0-9]*.jar "$HOME"/.m2/repository/org/ow2/asm/*/asm-[0-9]*.jar; do
      if [ -f "$f" ]; then echo "${f##*/asm-} $f"; fi
    done | sort -V | tail -1 | cut -d' ' -f2-)
  fi
  [ -n "$ASM_JAR" ] && [ -f "$ASM_JAR" ] || { echo "ERROR: ASM jar not found; set ASM_JAR"; exit 1; }
  # The java/*/build.sh scripts take this one rather than their own first match.
  export ASM_JAR
  # The AU57x steering-wheel zoom for the CarPlay map: a Java patch, built on
  # the host (no QNX tools involved). tests/wheelzoom_check.sh checks it
  # against a converted stock lsd.jar, which is not in the repository;
  # tests/navasiazoom_check.sh the Chinese K1006_2's.
  javac -cp "$ASM_JAR" -d "$ROOT/tools" "$ROOT/tools/StripFrames.java"
  trap 'rm -f "$ROOT/tools/StripFrames.class" "$ROOT/tools/StripFrames\$1.class"' EXIT
  "$ROOT/java/wheelzoom/build.sh" "$ROOT/build"
  "$ROOT/java/navasiazoom/build.sh" "$ROOT/build"
  # The same for the VW navigation's cockpit map (Skoda P4526):
  # tests/vwwheelzoom_check.sh checks it against that train's lsd.jar.
  "$ROOT/java/vwwheelzoom/build.sh" "$ROOT/build"
  # The AU57x cockpit map view for the CarPlay map and the HUD turn arrows
  # (java/gfxkeep): tests/gfxkeep_logic_test.sh and tests/rgd_bridge_test.sh
  # run it against stand-ins of the stock classes.
  "$ROOT/java/gfxkeep/build.sh" "$ROOT/build"
  # The package's own Java features: ClusterMapStart.jar starts them from one
  # stock Android Auto class (as stock otherwise).
  "$ROOT/java/start/build.sh" "$ROOT/build"
  # ClusterMapAaTouch.jar: the Android Auto touchpad cursor.
  "$ROOT/java/aatouch/build.sh" "$ROOT/build"
  # ClusterMapSoftkeys.jar: the soft keys around the knob as a D-pad.
  "$ROOT/java/softkeys/build.sh" "$ROOT/build"
  # The A3 8V Android Auto cover art (java/androidadio, #195), built against
  # stand-ins of the stock classes, so no firmware file is needed.
  "$ROOT/java/androidadio/build.sh" "$ROOT/build"
  # One shared replacement listener dispatches to either optional A3 module.
  "$ROOT/java/a3bootstrap/build.sh" "$ROOT/build"
  "$ROOT/java/vcviewswitch/build.sh" "$ROOT/build"
  if jar tf "$ROOT/build/AAcoverart_hook.jar" | grep -Fx 'de/audi/app/terminalmode/smartphone/androidauto2/AndroidAuto2ListenerDistributor.class' >/dev/null ||
     jar tf "$ROOT/build/VCViewSwitch.jar" | grep -Fx 'de/audi/app/terminalmode/smartphone/androidauto2/AndroidAuto2ListenerDistributor.class' >/dev/null; then
    echo "REJECTED: optional A3 modules must not package duplicate listener replacements" >&2
    exit 1
  fi
  jar tf "$ROOT/build/A3JavaBootstrap.jar" |
    grep -qx 'de/audi/app/terminalmode/smartphone/androidauto2/AndroidAuto2ListenerDistributor.class' ||
    { echo "REJECTED: shared A3 listener replacement is missing"; exit 1; }
  if [ "${SKIP_JAVA_TESTS:-0}" = 1 ]; then
    echo "Java checks skipped (quick build): run ./build_local.sh before committing"
    rm -f "$ROOT/tools/StripFrames.class" "$ROOT/tools/StripFrames\$1.class"
    return 0
  fi
  local stamp
  stamp=$(java_test_inputs)
  if [ "${FORCE_TESTS:-0}" != 1 ] && [ -f "$ROOT/build/java-tests.ok" ] &&
     [ "$(cat "$ROOT/build/java-tests.ok")" = "$stamp" ]; then
    echo "Java checks: nothing they read changed since they passed (FORCE_TESTS=1 runs them)"
    rm -f "$ROOT/tools/StripFrames.class" "$ROOT/tools/StripFrames\$1.class"
    return 0
  fi
  rm -f "$ROOT/build/java-tests.ok"
  # The checks run side by side, each into its own log. gfxkeep, rgd_bridge
  # and wheelzoom write the same files in /tmp (the CarPlay state and pid,
  # the gfx log), so those three stay one after another in one chain. The
  # wheel-zoom jar also carries the wheel keys, media tab, TEL and CAR keys
  # (Flux-Hub, #236-#238, #249): each has a logic test against fakes. The VW
  # wheel zoom's test writes the same CarPlay state and pid, so it joins the chain.
  TL=$(mktemp -d)
  local -a tpid tname
  (
    "$ROOT/tests/gfxkeep_logic_test.sh" "$ROOT/build/ClusterMapGfxKeep.jar" ||
      { echo "REJECTED: tests/gfxkeep_logic_test.sh failed"; exit 1; }
    "$ROOT/tests/rgd_bridge_test.sh" ||
      { echo "REJECTED: tests/rgd_bridge_test.sh failed"; exit 1; }
    LC_ALL=C "$ROOT/tests/wheelzoom_logic_test.sh" "$ROOT/build/ClusterMapWheelZoom.jar" ||
      { echo "REJECTED: tests/wheelzoom_logic_test.sh failed"; exit 1; }
    LC_ALL=C "$ROOT/tests/vwwheelzoom_logic_test.sh" "$ROOT/build/ClusterMapVWWheelZoom.jar" ||
      { echo "REJECTED: tests/vwwheelzoom_logic_test.sh failed"; exit 1; }
  ) > "$TL/tmp-chain.log" 2>&1 &
  tpid+=($!); tname+=(tmp-chain)
  for t in wheelkeys mediatext telkey carkey; do
    ( LC_ALL=C "$ROOT/tests/${t}_logic_test.sh" "$ROOT/build/ClusterMapWheelZoom.jar" ||
        { echo "REJECTED: tests/${t}_logic_test.sh failed"; exit 1; } ) > "$TL/$t.log" 2>&1 &
    tpid+=($!); tname+=("$t")
  done
  # The touchpad cursor's input, look and announcement against stand-ins of
  # the stock classes. It writes the look's files in /tmp, which no other
  # check uses.
  ( LC_ALL=C "$ROOT/tests/aatouch_logic_test.sh" "$ROOT/build/ClusterMapAaTouch.jar" ||
      { echo "REJECTED: tests/aatouch_logic_test.sh failed"; exit 1; } ) > "$TL/aatouch.log" 2>&1 &
  tpid+=($!); tname+=(aatouch)
  ( LC_ALL=C "$ROOT/tests/softkeydpad_logic_test.sh" "$ROOT/build/ClusterMapSoftkeys.jar" ||
      { echo "REJECTED: tests/softkeydpad_logic_test.sh failed"; exit 1; } ) > "$TL/softkeydpad.log" 2>&1 &
  tpid+=($!); tname+=(softkeydpad)
  tfail=0
  for i in "${!tpid[@]}"; do
    if ! wait "${tpid[$i]}"; then
      tfail=1
      grep REJECTED "$TL/${tname[$i]}.log" || echo "REJECTED: ${tname[$i]} failed"
      echo "--- last lines of ${tname[$i]}:"; tail -20 "$TL/${tname[$i]}.log"
    fi
  done
  rm -rf "$TL"
  [ "$tfail" = 0 ] || exit 1
  echo "$stamp" > "$ROOT/build/java-tests.ok"
  rm -f "$ROOT/tools/StripFrames.class" "$ROOT/tools/StripFrames\$1.class"
}

package() {
  # SD card layout. Everything of ours sits in one folder; the green menu screen
  # goes where the MQB Coding MIB2 Toolbox looks for custom screens.
  #   ClusterMap/                 scripts, binaries, settings, docs
  #   Custom/GreenMenu/*.esd        menu screen (copied to the unit by the toolbox)
  S="$ROOT/dist/sdcard"; D="$S/ClusterMap"
  rm -rf "$S"; mkdir -p "$D/scripts" "$D/lib" "$D/GEM" "$D/docs" "$S/Custom/GreenMenu"
  cp "$ROOT/build/libgal_hook.so" "$ROOT/build/stream-player" "$ROOT/build/profile_check" "$D/"
  cp "$ROOT/build/libdmdt_flush.so" "$D/lib/"
  mkdir -p "$D/hwcheck"
  cp "$ROOT/build/nvprobe" "$ROOT/tools/nvprobe/clip_800x480.h264" "$ROOT/tools/nvprobe/clip_800x480.expect" "$D/hwcheck/"
  # The clip's size, so the green menu's check can tell a cut-short copy
  # from a decoder that fails (#94: 44 of 62656 bytes reached the decoder).
  wc -c < "$ROOT/tools/nvprobe/clip_800x480.h264" | tr -d ' ' > "$D/hwcheck/clip_800x480.size"
  mkdir -p "$D/carplay"
  cp "$ROOT/build/libcarplay_cluster.so" "$ROOT/build/carplay_cover" "$ROOT/carplay/carplay_cluster.sh" "$D/carplay/"
  cp "$ROOT/build/ClusterMapWheelZoom.jar" "$ROOT/build/ClusterMapNavAsiaZoom.jar" "$ROOT/build/ClusterMapVWWheelZoom.jar" "$ROOT/build/ClusterMapGfxKeep.jar" "$ROOT/build/ClusterMapStart.jar" "$ROOT/build/ClusterMapAaTouch.jar" "$ROOT/build/ClusterMapSoftkeys.jar" "$ROOT/build/AAcoverart_hook.jar" "$ROOT/build/VCViewSwitch.jar" "$ROOT/build/A3JavaBootstrap.jar" "$D/carplay/"
  cp "$ROOT/thirdparty/mhi2_altscreen_carplay/LICENSE" "$D/carplay/mhi2_altscreen_carplay.LICENSE"
  # The install scripts treat their own folder as the package root.
  cp "$ROOT"/scripts/enable_hook.sh "$ROOT"/scripts/disable_hook.sh "$ROOT"/scripts/collect_logs.sh \
     "$ROOT"/scripts/turn_by_turn.sh "$ROOT"/scripts/lsd_jar.sh "$D/"
  mkdir -p "$D/thirdparty" && cp "$ROOT"/thirdparty/mib2-android-auto-vc/VCAndroidAuto.jar "$ROOT"/thirdparty/mib2-android-auto-vc/VCAndroidAutoMusic.jar "$ROOT"/thirdparty/mib2-android-auto-vc/VCAndroidAutoMusic_K3342.jar "$ROOT"/thirdparty/mib2-android-auto-vc/VCAndroidAutoTurns.jar "$ROOT"/thirdparty/mib2-android-auto-vc/VCAndroidAutoTurns_K3342.jar "$D/thirdparty/" && \
     cp "$ROOT"/thirdparty/mib2-android-auto-vc/LICENSE "$D/thirdparty/VCAndroidAuto.LICENSE"
  cp "$ROOT"/thirdparty/mib2-toolbox/NavActiveIgnore.jar "$D/thirdparty/" && cp "$ROOT"/thirdparty/mib2-toolbox/LICENSE "$D/thirdparty/NavActiveIgnore.LICENSE"
  # The Audi build, for AU57x (thirdparty/navactiveignore-audi/README.md).
  cp "$ROOT"/thirdparty/navactiveignore-audi/NavActiveIgnore.jar "$D/thirdparty/NavActiveIgnore_Audi.jar" && \
     cp "$ROOT"/thirdparty/navactiveignore-audi/LICENSE "$D/thirdparty/NavActiveIgnore_Audi.LICENSE"
  # The cp lines above go on past a missing file: stop here instead.
  for j in VCAndroidAuto VCAndroidAutoMusic VCAndroidAutoMusic_K3342 VCAndroidAutoTurns VCAndroidAutoTurns_K3342 NavActiveIgnore NavActiveIgnore_Audi; do
    [ -s "$D/thirdparty/$j.jar" ] || { echo "REJECTED: thirdparty/$j.jar missing (is it still tracked in git?)"; exit 1; }
  done
  cp "$ROOT/scripts/lib_app_mount.sh" "$ROOT/scripts/hook_status.sh" "$ROOT/scripts/lib_resolve_hook_log.sh" \
     "$ROOT/scripts/lib_unit.sh" "$ROOT/scripts/window_fix.sh" \
     "$ROOT/scripts/lib_cluster_frame.sh" "$ROOT/scripts/full_frame.sh" "$ROOT/scripts/menu_switch.sh" "$ROOT/scripts/soft_restart.sh" \
     "$ROOT/scripts/lib_keep_settings.sh" "$ROOT/scripts/unit_probe.sh" "$ROOT/scripts/lib_settings_app.sh" \
     "$ROOT/scripts/lib_carplay_view.sh" "$ROOT/scripts/apply_setting.sh" \
     "$ROOT/scripts/reset_aa_size.sh" "$ROOT/scripts/reset_carplay_size.sh" "$D/scripts/"
  cp "$ROOT"/greenmenu/GEM/*.sh "$D/GEM/"
  # The settings page (mib-settings), only when its build folder is given: installed by the
  # green menu switch alone, never by the installer.
  if [ -n "${MIBSETTINGS_BUILD:-}" ]; then
    sh "$ROOT/tools/add_settings_app.sh" "$D" "$MIBSETTINGS_BUILD" || exit 1
  fi
  cp "$ROOT/greenmenu/cluster-map.esd" "$S/Custom/GreenMenu/"
  # Software-update route: the same screen, copied to the unit by the update
  # itself, plus the final script that runs the installer.
  cp "$ROOT/greenmenu/cluster-map.esd" "$D/GEM/"
  mkdir -p "$D/final" && cp "$ROOT/swdl/finalScript.sh" "$ROOT/swdl/update_run.sh" "$D/final/"
  # A ready-made marker, so nobody has to create a file by hand.
  mkdir -p "$D/to uninstall, move this file up one folder"
  printf 'While a file whose name starts with UNINSTALL is in the ClusterMap folder,\r\nrunning the update from this card REMOVES the cluster map and restores the\r\noriginal state. Move this file back here (or delete it) to install again.\r\n' > "$D/to uninstall, move this file up one folder/UNINSTALL.txt"
  mkdir -p "$D/to only check compatibility, move this file up one folder"
  printf 'While a file whose name starts with COLLECT is in the ClusterMap folder,\r\nrunning the update from this card INSTALLS NOTHING. It writes a compatibility\r\ncheck to update_result.txt and copies the files a port needs to porting_<train>/.\r\nOnly the menu screen file is copied to the unit. Move this file back here to install.\r\n' > "$D/to only check compatibility, move this file up one folder/COLLECT.txt"
  # Empty, as in M.I.B.: with this name the unit starts the update by itself
  # when the card goes in (no service menu). On by default; update_run.sh
  # renames it to _Swdlautorun.txt when the install finishes, so the update
  # does not start again with the card still in. Rename it back to
  # _Swdlautorun.txt to switch autorun off.
  : > "$S/Swdlautorun.txt"
  cp "$ROOT/config/gal_dualscreen.conf" "$D/gal_dualscreen.conf"
  # The shipped settings, untouched: the installer compares the card's copy
  # with it to find the owner's own lines (scripts/lib_keep_settings.sh).
  cp "$ROOT/config/gal_dualscreen.conf" "$D/scripts/gal_dualscreen.default.conf"
  # Which package this card is: the installer keeps the owner's lines only
  # when the card is a different package from the last install's.
  printf '%s\n' "${RELEASE_VERSION:-$BUILD_ID}" > "$D/scripts/package_version.txt"
  cp "$ROOT/config/profiles.conf" "$D/profiles.conf"
  cp "$ROOT/README.md" "$ROOT/docs/Install.md" "$D/docs/"
  cp "$ROOT/LICENSE" "$D/LICENSE"
  # The unit's shell needs LF line endings and plain ASCII in everything it runs.
  python3 "$ROOT/tools/check_scripts.py" "$D" || { echo "REJECTED: scripts use something units lack"; exit 1; }
  # What the unit's shell does differently from this machine's (docs/Unit-shell.md).
  python3 "$ROOT/tools/unit_shell_lint.py" "$D" || { echo "REJECTED: a script has a shape the unit's shell treats differently"; exit 1; }
  # Options the unit's own tools list in their help (copies off owners' units, kept privately; skipped without them).
  python3 "$ROOT/tools/unit_tool_options.py" "$D" || { echo "REJECTED: a script gives a unit tool an option it lacks"; exit 1; }
  sh "$ROOT/tests/unit_shell_lint_test.sh" >/dev/null || { echo "REJECTED: tests/unit_shell_lint_test.sh failed"; exit 1; }
  # Faults that reached a release once must not come back (docs/Development.md, "Settled parts").
  sh "$ROOT/tests/regression_guards.sh" || { echo "REJECTED: a regression guard failed"; exit 1; }
  sh "$ROOT/tests/profile_check_test.sh" >/dev/null || { echo "REJECTED: tests/profile_check_test.sh failed"; exit 1; }
  # Every event= log line has a meaning in docs/log_meanings.tsv and docs/Logs.md is current.
  sh "$ROOT/tests/log_dictionary_test.sh" || { echo "REJECTED: tests/log_dictionary_test.sh failed"; exit 1; }
  sh "$ROOT/tests/cluster_frame_test.sh" >/dev/null || { echo "REJECTED: tests/cluster_frame_test.sh failed"; exit 1; }
  cc -O1 -I "$ROOT/src" "$ROOT/tests/hd_frame_insets_test.c" -o "$ROOT/build/hd_frame_insets_test" &&
     "$ROOT/build/hd_frame_insets_test" >/dev/null || { echo "REJECTED: tests/hd_frame_insets_test.c failed"; exit 1; }
  cc -O1 -I "$ROOT/src" "$ROOT/tests/nav_rgd_test.c" "$ROOT/src/nav_rgd.c" -o "$ROOT/build/nav_rgd_test" &&
     "$ROOT/build/nav_rgd_test" >/dev/null || { echo "REJECTED: tests/nav_rgd_test.c failed"; exit 1; }
  cc -O1 -I "$ROOT/src" -DFC_YIELD_TEST "$ROOT/tests/fc_yield_test.c" "$ROOT/src/fc_yield.c" -o "$ROOT/build/fc_yield_test" &&
     "$ROOT/build/fc_yield_test" >/dev/null || { echo "REJECTED: tests/fc_yield_test.c failed"; exit 1; }
  bash "$ROOT/tests/carplay_cover_test.sh" >/dev/null 2>&1 || { echo "REJECTED: tests/carplay_cover_test.sh failed"; exit 1; }
  # The cockpit picture's brightness for the touchpad cursor (player/picture.h).
  c++ -std=c++11 -O1 "$ROOT/tests/cursor_picture_test.cc" -o "$ROOT/build/cursor_picture_test" &&
     "$ROOT/build/cursor_picture_test" >/dev/null || { echo "REJECTED: tests/cursor_picture_test.cc failed"; exit 1; }
  bad=$(perl -ne 'if (/\r|[^\x00-\x7F]/) { print "$ARGV\n"; close ARGV }' "$D"/*.sh "$D"/scripts/*.sh "$D"/GEM/*.sh "$D"/final/*.sh "$D"/carplay/*.sh "$S"/Custom/GreenMenu/*.esd "$D"/gal_dualscreen.conf | sort -u)
  [ -z "$bad" ] || { echo "REJECTED: CR or non-ASCII in: $bad"; exit 1; }
  (cd "$D" && shasum -a 256 libgal_hook.so stream-player profile_check hwcheck/nvprobe hwcheck/clip_800x480.h264 profiles.conf lib/libdmdt_flush.so carplay/libcarplay_cluster.so carplay/carplay_cover carplay/ClusterMapWheelZoom.jar carplay/ClusterMapNavAsiaZoom.jar carplay/ClusterMapVWWheelZoom.jar carplay/ClusterMapGfxKeep.jar carplay/ClusterMapStart.jar carplay/ClusterMapAaTouch.jar carplay/ClusterMapSoftkeys.jar carplay/AAcoverart_hook.jar carplay/VCViewSwitch.jar carplay/A3JavaBootstrap.jar > SHA256SUMS.txt)
  python3 "$ROOT/tools/make_metainfo.py" "$S" "${RELEASE_VERSION:-$BUILD_ID}"
  VER=${RELEASE_VERSION:-$BUILD_ID}
  # The zip goes beside sdcard/, not into it: sdcard/ is what owners copy.
  Z="$ROOT/dist/mib-cluster-map_$VER.zip"
  rm -f "$ROOT"/dist/*.zip "$ROOT"/dist/*.sha256 "$S"/*.zip
  (cd "$S" && zip -qr -X "$Z" ClusterMap Custom metainfo2.txt Swdlautorun.txt -x '*.DS_Store' -x '._*')
  (cd "$ROOT/dist" && shasum -a 256 "$(basename "$Z")" > "$(basename "$Z").sha256")
  echo "Packaged: $S"; echo "Archive:  $Z"
  (cd "$S" && find . -type f | sort)
}

# One step into build/stage-NAME.log in the background; stage_wait prints
# the logs in the order given, with each step's time, and fails if any did.
# The hook and the player each have their own container; Java is built on
# this machine, so the three overlap and "all" takes about as long as the
# slowest of them.
STAGE_START=$SECONDS
declare -a stage_pid stage_name stage_t0
stage() {
  local name=$1; shift
  stage_t0+=($SECONDS)
  ( "$@" ) > "$ROOT/build/stage-$name.log" 2>&1 &
  stage_pid+=($!); stage_name+=("$name")
}
stage_wait() {
  local i rc fail=0 times=""
  for i in "${!stage_pid[@]}"; do
    rc=0; wait "${stage_pid[$i]}" || rc=$?
    echo "===== ${stage_name[$i]}"
    cat "$ROOT/build/stage-${stage_name[$i]}.log"
    if [ "$rc" = 0 ]; then
      times="$times ${stage_name[$i]} done by $((SECONDS - stage_t0[$i])) s;"
    else
      times="$times ${stage_name[$i]} FAILED;"; fail=1
    fi
  done
  echo "===== times:$times total $((SECONDS - STAGE_START)) s"
  [ "$fail" = 0 ] || { echo "REJECTED: a build step failed (its log is above)"; exit 1; }
}

case "$WHAT" in
  hook) build_hook ;;
  player) build_player ;;
  java) build_java ;;
  all)
    need_image   # once, so the two container steps do not both load it
    stage hook build_hook
    stage player build_player
    stage java build_java
    stage_wait
    t=$SECONDS; package; echo "===== package: $((SECONDS - t)) s, total $((SECONDS - STAGE_START)) s" ;;
  quick)
    export SKIP_JAVA_TESTS=1
    need_image
    stage hook build_hook
    stage player build_player
    stage java build_java
    stage_wait
    t=$SECONDS; package; echo "===== package: $((SECONDS - t)) s, total $((SECONDS - STAGE_START)) s"
    echo "===== quick build: the Java checks did not run; run ./build_local.sh before committing" ;;
  package) package ;;
  simtest) sh "$ROOT/tests/unit_sim/run.sh" "$ROOT/dist/sdcard" ;;
  *) echo "usage: $0 [all|quick|hook|player|java|package|simtest]"; exit 2 ;;
esac
