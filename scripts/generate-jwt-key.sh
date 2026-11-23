#!/bin/sh
# Creates the RSA private key that identity-service uses to sign access tokens (RS256).
#   ./scripts/generate-jwt-key.sh [file]     default: infra/secrets/jwt-private.pem
# Keep the file secret (it is in .gitignore). The public key is published by identity-service as JWKS.
set -eu
out="${1:-infra/secrets/jwt-private.pem}"
if [ -e "$out" ]; then
  echo "$out already exists - not overwriting (all issued tokens would become invalid)" >&2
  exit 1
fi
mkdir -p "$(dirname "$out")"
umask 077
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out "$out"
echo "Created $out (PKCS#8, RSA 3072). Mount it into identity-service and set JWT_PRIVATE_KEY_FILE."
