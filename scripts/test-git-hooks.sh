#!/bin/sh
set -eu
root=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d "${TMPDIR:-/tmp}/wristspan-hooks-test.XXXXXX")
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
cd "$tmp"
git init -q
git config user.name "WristSpan Hook Test"
git config user.email "hook-test@example.invalid"
mkdir .husky scripts
cp "$root/.husky/pre-commit" "$root/.husky/commit-msg" .husky/
cp "$root"/scripts/check-*.sh scripts/
HUSKY=1 "$root/node_modules/.bin/husky"
export HUSKY=1
printf 'clean\n' > clean.txt
git add clean.txt
if git commit -qm "Bad subject" > result.log 2>&1; then
    printf '%s\n' 'Nonconforming subject unexpectedly passed' >&2
    exit 1
fi
grep -q 'Conventional Commit' result.log
git commit -qm "test: accept a conventional commit"
printf 'trailing space \n' > whitespace.txt
git add whitespace.txt
if git commit -qm "test: reject whitespace" > result.log 2>&1; then
    printf '%s\n' 'Whitespace unexpectedly passed' >&2
    exit 1
fi
grep -q 'trailing whitespace' result.log
git reset -q HEAD -- whitespace.txt
printf 'fake fixture\n' > demo.keystore
git add demo.keystore
if git commit -qm "test: reject signing material" > result.log 2>&1; then
    printf '%s\n' 'Signing path unexpectedly passed' >&2
    exit 1
fi
grep -q 'private data' result.log
git reset -q HEAD -- demo.keystore
printf '%s%s\n' 'gsk_' 'testfixture012345678901234567890' > secret.txt
git add secret.txt
if git commit -qm "test: reject a token" > result.log 2>&1; then
    printf '%s\n' 'Credential fixture unexpectedly passed' >&2
    exit 1
fi
grep -q 'contain a credential' result.log
printf '%s\n' 'Git hook smoke tests passed.'
