#!/bin/sh
# Creates the RSA private key that identity-service uses to sign access tokens (RS256):
#   ./scripts/generate-jwt-key.sh          -> infra/secrets/jwt-private.pem
# Keep the file secret (infra/secrets/ is in .gitignore). The public key is published by identity-service as JWKS.
# Use it with:  docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d
set -eu
cd "$(dirname "$0")/.."
dir=infra/secrets
out="$dir/jwt-private.pem"
if [ -e "$out" ]; then
  echo "$out already exists - not overwriting (all issued tokens would become invalid)" >&2
  exit 1
fi
mkdir -p "$dir"
chmod 700 "$dir"     # only you can open the directory on this machine
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out "$out"
# Readable by the non-root user inside the container (a different uid than yours). Other local users
# still cannot reach it because the directory is 700.
chmod 644 "$out"
echo "Created $out (PKCS#8, RSA 3072)."
echo "Start with: docker compose -f docker-compose.yml -f docker-compose.jwt-key.yml up -d"
