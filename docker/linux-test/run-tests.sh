#!/bin/sh
# Runs inside the linux-test container. The repository is mounted read-only at /src; it is copied to
# /work (without build outputs) so the Windows host's build state is never touched.
set -eu

tar -C /src \
    --exclude=./build --exclude=./buildSrc/build --exclude=./.gradle --exclude=./buildSrc/.gradle \
    --exclude=./vendor --exclude=./references --exclude=./.git \
    -cf - . | tar -C /work -xf -

echo "== ProjectLibre package files (jar / launchers) =="
grep -E '\.jar$|/bin/' /opt/projectlibre-files.txt || true

# The wrapper may have been checked out with CRLF line endings on Windows.
sed -i 's/\r$//' gradlew
chmod +x gradlew

# -PguiCheck opens generated files in the real ProjectLibre GUI, which needs a display: use a virtual one.
case " $* " in
    *" -PguiCheck "*) run="xvfb-run -a -s \"-screen 0 1600x1000x24\"" ;;
    *) run="" ;;
esac
status=0
eval "$run" ./gradlew --no-daemon --console=plain installDist test "$@" || status=$?

# Optional: mount a host folder at /out to get the test reports and GUI screenshots back.
if [ -d /out ]; then
    rm -rf /out/gui-check /out/test-report
    [ -d build/gui-check ] && cp -r build/gui-check /out/gui-check
    [ -d build/reports/tests/test ] && cp -r build/reports/tests/test /out/test-report
fi

echo "== test results (tests / skipped / failures / errors) =="
for f in build/test-results/test/TEST-*.xml; do
    sed -n 's/.*<testsuite name="\([^"]*\)" tests="\([0-9]*\)" skipped="\([0-9]*\)" failures="\([0-9]*\)" errors="\([0-9]*\)".*/\1  \2 \/ \3 \/ \4 \/ \5/p' "$f"
done

echo "== librelib doctor =="
build/install/librelib/bin/librelib doctor

exit $status
