#!/bin/bash
# Run JBGame. Reads universe/config/application.conf.
set -e
cd "$(dirname "$0")"
JBEND_DIR="$(cd "${JBEND_DIR:-../JBend}" && pwd)"
[ -d universe/out/com/game ] || ./build.sh
if [ ! -f universe/config/application.conf ]; then
    cp universe/config/application.conf.example universe/config/application.conf
    echo "Created universe/config/application.conf from the example. Edit the database settings in it."
fi
cd universe
exec java -cp "out:$JBEND_DIR/JBend.jar:$JBEND_DIR/universe/res/lib/mysql-connector-java-8.0.19/mysql-connector-java-8.0.19.jar" com.Main "$@"
