#!/bin/sh
# Copies the pre-built SDK profile into this user's DSH home on first use and
# then hands the process over to the harness (stdio stays attached to Docker).
set -eu

: "${DSH_HOME:=/data/dsh-home}"
export DSH_HOME

mkdir -p "$DSH_HOME"
if [ ! -f "$DSH_HOME/profiles/sdk/package.json" ]; then
    echo "[entrypoint] initializing DSH home at $DSH_HOME" >&2
    cp -a /opt/dsh-template/. "$DSH_HOME"/
    # Never reuse the build-time credentials/anonymous id: every session must
    # get its own secrets, and DSH will create them with owner-only mode 600.
    rm -f "$DSH_HOME/.credentials.yaml" "$DSH_HOME/.anonymous-user-id"
fi

exec dsh "$@"
