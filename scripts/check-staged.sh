#!/bin/sh
set -eu

git diff --cached --check

if ! git diff --cached --quiet --diff-filter=ACMR -- \
    ':(glob,icase)**/*.jks' ':(glob,icase)**/*.keystore' \
    ':(glob,icase)**/*.p12' ':(glob,icase)**/*.pem' ':(glob,icase)**/*.key' \
    ':(glob,icase)**/groq-api-key' ':(glob,icase)**/.env' \
    ':(glob,icase)**/keystore.properties' ':(glob,icase)**/*.apk' \
    ':(glob,icase)**/*.aab' ':(glob,icase)**/*.apks' \
    ':(glob,icase)**/*.ogg' ':(glob,icase)**/*.opus' ':(glob,icase)**/*.wav' \
    ':(glob,icase)**/*.speech.json'; then
    printf '%s\n' 'Commit blocked: staged files include private data, signing material, or build outputs.' >&2
    exit 1
fi

if git diff --cached --no-color --no-ext-diff --unified=0 | \
    awk 'substr($0,1,1)=="+" && substr($0,1,3)!="+++"' | \
    LC_ALL=C grep -Eq 'gsk_[A-Za-z0-9_-]{20,}|-----BEGIN ([A-Z]+ )*PRIVATE KEY-----'; then
    printf '%s\n' 'Commit blocked: staged changes appear to contain a credential.' >&2
    exit 1
fi
