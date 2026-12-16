#!/bin/sh
set -eu

subject=$(sed -n '1{s/\r$//;p;}' "$1")
case "$subject" in
    "Merge "*|'Revert "'*'"') exit 0 ;;
    "fixup! "*|"squash! "*) subject=${subject#*\! } ;;
esac
if [ "${#subject}" -le 100 ] && printf '%s\n' "$subject" | LC_ALL=C grep -Eq \
    '^(build|chore|ci|docs|feat|fix|perf|refactor|revert|style|test)(\([a-z0-9][a-z0-9._/-]*\))?!?: [^[:space:]].*$'; then
    exit 0
fi
printf '%s\n' 'Use a Conventional Commit subject (100 characters max), e.g. fix(android): resolve CI failure.' >&2
exit 1
