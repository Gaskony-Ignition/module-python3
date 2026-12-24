#!/bin/sh
# Runs inside the Designer container (tests/designer-image). Starts the real Designer for $GATEWAY with the probe agent,
# or, with SCOPE=C and PROJECT=<name>, the real Vision client of that project (tests/vision.js), the way the gateway's
# lib/core/launch/legacyClient.sh starts one: the same launch client, scope C, main ClientLaunchHook.
R=/usr/local/bin/ignition/lib/runtime
mkdir -p "$HOME/.ignition/clientlauncher-data" && cd "$HOME" || exit 1
# the launch client copies itself from here into its cache, where the native launcher would have left it
cp /usr/local/bin/ignition/lib/core/launch/launchclient.jar "$HOME/.ignition/clientlauncher-data/launchclient.jar"
OPENS=""
for m in java.desktop/java.awt java.desktop/java.awt.event java.desktop/javax.swing java.desktop/javax.swing.tree java.desktop/javax.swing.plaf java.desktop/javax.swing.plaf.basic java.desktop/javax.swing.plaf.synth java.base/java.lang java.base/java.util; do OPENS="$OPENS --add-opens=$m=ALL-UNNAMED"; done
for m in java.desktop/com.apple.eawt java.desktop/com.sun.java.swing.plaf.windows java.desktop/sun.awt java.desktop/sun.awt.image java.desktop/sun.awt.shell java.desktop/sun.awt.windows java.desktop/sun.swing java.desktop/sun.swing.plaf.synth java.desktop/sun.swing.table java.desktop/sun.print java.base/sun.security.action; do OPENS="$OPENS --add-exports=$m=ALL-UNNAMED"; done
if [ "${SCOPE:-D}" = C ]; then
  ARGS="-Dignition.gateway.addr.0=$GATEWAY -Dignition.main=com.inductiveautomation.factorypmi.application.runtime.ClientLaunchHook -Dignition.project=$PROJECT -Dignition.runtimeOverride=true -Dignition.edition= -Dignition.plugins= -Xms128M -Xmx1024M -Dignition.memory.init=128M -Dignition.memory.max=1024M -Dignition.screen=0 -Dignition.scope=C"
else
  ARGS="-Dignition.gateway.addr.0=$GATEWAY -Dignition.main=com.inductiveautomation.ignition.designer.DesignerStartupHook -Dignition.edition= -Dignition.plugins= -Xms128M -Xmx1024M -Dignition.memory.init=128M -Dignition.memory.max=1024M -Dignition.screen=0 -Dignition.scope=D"
fi
MAIN=com.inductiveautomation.ignition.client.launch.BootstrapSwing
# A Vision client (scope C, -Dignition.runtimeOverride=true as legacyClient.sh passes) runs in the launch client's own JVM:
# it is started with the probe.
if [ "${SCOPE:-D}" = C ]; then
  exec $R/jre-nix/bin/java -Duser.home="$HOME" $JAVA_EXTRA -javaagent:/opt/dprobe.jar=$PROBE_PORT -classpath /usr/local/bin/ignition/lib/core/launch/launchclient.jar $OPENS $ARGS -Dignition.launchts=$(date +%s000) $MAIN
fi
# 1. the launch client fills its cache from the gateway (the Designer's jars and the runtime it wants), then starts
#    the Designer in a second JVM and exits. That JVM is stopped: it carries no probe.
$R/jre-nix/bin/java -Duser.home="$HOME" -classpath /usr/local/bin/ignition/lib/core/launch/launchclient.jar $OPENS $ARGS -Dignition.launchts=$(date +%s000) $MAIN > "$HOME/launch1.log" 2>&1
cat "$HOME/launch1.log"
pkill -f 'ignition.retarget.token'
sleep 2
# 2. the Designer under test: the runtime the gateway asked for, from the cache, started directly (so it does not relaunch)
RT=$(ls -d "$HOME"/.ignition/cache/resources/runtimes/*/bin/java | head -1)
LC=$(ls -t "$HOME"/.ignition/cache/launchclient_*.jar | head -1)
[ -x "$RT" ] && [ -f "$LC" ] || { echo "no cached runtime or launch client"; exit 1; }
echo "${SCOPE:-D}: $RT with $LC"
exec "$RT" -Duser.home="$HOME" $JAVA_EXTRA -javaagent:/opt/dprobe.jar=$PROBE_PORT -classpath "$LC" $OPENS $ARGS -Dignition.launchts=$(date +%s000) $MAIN
