#!/bin/bash
# Build JBGame against JBend. JBend is expected next to this repository
# (../JBend); set JBEND_DIR to point somewhere else.
set -e
cd "$(dirname "$0")"
JBEND_DIR="${JBEND_DIR:-../JBend}"
if [ ! -f "$JBEND_DIR/JBend.jar" ]; then
    echo "Building JBend in $JBEND_DIR ..."
    "$JBEND_DIR/build.sh"
fi
rm -rf universe/out
mkdir -p universe/out
javac --release 11 -nowarn -d universe/out -cp "$JBEND_DIR/JBend.jar" $(find universe/src -name '*.java')
echo "Built JBGame into universe/out"
