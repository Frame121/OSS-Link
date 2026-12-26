#!/bin/sh
# Builds build/OSSLink-<version>-plugin.jar with plain javac and tests the relay. The mod: sh build.sh all (needs Gradle).
set -e
cd "$(dirname "$0")"
VERSION=$(cat VERSION)
if [ -z "$JDK" ]; then
  if [ -d ../OSS-Phone/libs-cp/jdk-25/bin ]; then JDK="$PWD/../OSS-Phone/libs-cp/jdk-25/bin"; else JDK="$(dirname "$(command -v javac)")"; fi
fi
case "$(uname)" in MINGW*|MSYS*|CYGWIN*) SEP=';' ;; *) SEP=':' ;; esac
O=build/work
rm -rf "$O" && mkdir -p "$O/core" "$O/api" "$O/plugin" "$O/test"
# Java 8, for servers from 1.8 on.
"$JDK/javac" --release 8 -Xlint:-options -encoding UTF-8 -d "$O/core" $(find server/core/src -name '*.java')
"$JDK/javac" -encoding UTF-8 -cp "$O/core" -d "$O/test" server/core/test/*.java
"$JDK/java" -cp "$O/core$SEP$O/test" RelayTest > "$O/relay.txt" || { cat "$O/relay.txt"; exit 1; }
tail -1 "$O/relay.txt"
"$JDK/java" -cp "$O/core$SEP$O/test" TurnTest > "$O/turn.txt" || { cat "$O/turn.txt"; exit 1; }
tail -1 "$O/turn.txt"
"$JDK/javac" --release 8 -Xlint:-options -encoding UTF-8 -d "$O/api" $(find server/plugin/api -name '*.java')
"$JDK/javac" --release 8 -Xlint:-options -encoding UTF-8 -cp "$O/core$SEP$O/api" -d "$O/plugin" $(find server/plugin/src -name '*.java')
cp -r "$O/core/." "$O/plugin/"
cp server/plugin/resources/config.yml LICENSE "$O/plugin/"
sed "s/@VERSION@/$VERSION/" server/plugin/resources/plugin.yml > "$O/plugin/plugin.yml"
"$JDK/jar" cfM "build/OSSLink-$VERSION-plugin.jar" -C "$O/plugin" .
echo "built build/OSSLink-$VERSION-plugin.jar"
if [ "$1" = all ]; then
  (cd server/mod && JAVA_HOME="$(dirname "$JDK")" sh ./gradlew -q build)
  echo "built build/OSSLink-$VERSION-fabric.jar"
fi
