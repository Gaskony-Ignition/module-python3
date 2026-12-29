# syntax=docker/dockerfile:1
# The Ignition Designer in a container: the gateway image (IGNITION_IMAGE) already ships the Designer's launch client
# (lib/core/launch/launchclient.jar) and a Linux Java runtime (lib/runtime/jre-nix; 17 on 8.3, 25 on 2027); this adds the X client
# libraries and fonts a Swing window needs. The display (Xvfb) and the input (xdotool) are on the host running
# tests/designer.js; the X socket is mounted in.
#
# Behind an HTTPS-only proxy that re-signs TLS: build with --network host, --build-arg https_proxy=..., and
# --secret id=proxy_ca,src=<the proxy's CA bundle>; the packages are then fetched over https. tests/designer.js does this.
ARG IGNITION_IMAGE=inductiveautomation/ignition:8.3.10
FROM ${IGNITION_IMAGE}
USER root
RUN --mount=type=secret,id=proxy_ca,required=false,mode=0444 \
    if [ -s /run/secrets/proxy_ca ]; then \
      sed -i 's#http://\(archive\|security\).ubuntu.com#https://\1.ubuntu.com#g' /etc/apt/sources.list.d/*.sources /etc/apt/sources.list 2>/dev/null; \
      echo 'Acquire::https::CAInfo "/run/secrets/proxy_ca";' > /etc/apt/apt.conf.d/99proxyca; \
    fi \
 && apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      libx11-6 libxext6 libxrender1 libxtst6 libxi6 libfreetype6 fontconfig fonts-dejavu-core libgtk-3-0 \
 && rm -rf /var/lib/apt/lists/* /etc/apt/apt.conf.d/99proxyca
# At sign-in the 8.3 Designer uses Java's Desktop API, which needs GTK; without it the sign-in stops with "Desktop API
# is not supported on the current platform". There is no web browser here: any URL the Designer asks the desktop to open
# is written to $HOME/browse-urls.log instead.
COPY open-url.sh /usr/local/bin/open-url
COPY open-url.desktop /usr/share/applications/open-url.desktop
RUN chmod 755 /usr/local/bin/open-url \
 && printf '[Default Applications]\nx-scheme-handler/http=open-url.desktop\nx-scheme-handler/https=open-url.desktop\ntext/html=open-url.desktop\n' \
      > /usr/share/applications/mimeapps.list \
 && cp /usr/share/applications/mimeapps.list /usr/share/applications/defaults.list
USER 2003
ENTRYPOINT []
