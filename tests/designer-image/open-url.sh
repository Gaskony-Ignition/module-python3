#!/bin/sh
# The container's "web browser": records each URL the Designer asks to open (see Dockerfile).
echo "$1" >> "${HOME:-/tmp}/browse-urls.log"
