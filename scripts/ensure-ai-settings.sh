#!/usr/bin/env bash
set -euo pipefail

if [[ "$#" -ne 1 || ! -f "$1" ]]; then
    echo "Usage: $0 <default-settings-file>" >&2
    exit 2
fi

DATA_ROOT="${GALLERY_DATA_ROOT:-${HOME}/Gallery-App/data}"
SETTINGS_FILE="$DATA_ROOT/gallery/ai-settings.properties"
mkdir -p "$(dirname "$SETTINGS_FILE")"

if [[ -e "$SETTINGS_FILE" || -L "$SETTINGS_FILE" ]]; then
    echo "Preserving existing AI settings: $SETTINGS_FILE"
else
    temporary_file="$(mktemp "$DATA_ROOT/gallery/.ai-settings.XXXXXX")"
    trap 'rm -f "$temporary_file"' EXIT
    cp "$1" "$temporary_file"
    if ln "$temporary_file" "$SETTINGS_FILE" 2>/dev/null; then
        echo "Created default AI settings: $SETTINGS_FILE"
    elif [[ -e "$SETTINGS_FILE" || -L "$SETTINGS_FILE" ]]; then
        echo "Preserving existing AI settings: $SETTINGS_FILE"
    else
        echo "Could not create AI settings file: $SETTINGS_FILE" >&2
        exit 1
    fi
fi
