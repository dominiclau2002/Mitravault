import requests
from jose import jwt, jwk, JWTError
from jose.utils import base64url_decode
from fastapi import HTTPException, Header
from typing import Optional
from src.models.user_entity import UserRole
from src.models.user_schemas import TokenClaims
from src import config

# Simple in-memory JWKS cache — avoids a network call on every request
"""
Lambda works like this: AWS starts a container, runs your code, but keeps the container warm for future        
requests instead of shutting it down immediately. The next request reuses the same Python process — all        
module-level variables are still in memory. ie. we can still use the same jwks in cache if curret container/server is not tear down
"""
_jwks_cache: Optional[dict] = None


def _get_jwks() -> dict:
    global _jwks_cache
    if _jwks_cache is None:
        # fetch jwks from public url
        resp = requests.get(config.COGNITO_JWKS_URI, timeout=5)
        # checks if the fetch action raises an exception(indicates failure) and stop the function from progressing
        resp.raise_for_status()
        # update the cache
        _jwks_cache = resp.json()
    return _jwks_cache


def _find_public_key(kid: str) -> dict:
    jwks = _get_jwks()
    for key in jwks.get("keys", []):
        if key.get("kid") == kid:
            return key
    raise HTTPException(status_code=401, detail="Public key not found for token kid")


def validate_token(authorization: Optional[str] = Header(default=None)) -> TokenClaims:
    """
    FastAPI dependency — runs automatically before every route handler via Depends(validate_token).
    FastAPI reads the Authorization header from the incoming HTTP request and passes it in here.
    Returns TokenClaims (userId + role) on success. Raises HTTP 401 on any failure.
    """

    # Step 1: Check the Authorization header exists and has the right format.
    # Every request must include: Authorization: Bearer <token>
    # If missing or wrong format, reject immediately before touching the token.
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Missing or malformed Authorization header")

    # Strip the "Bearer " prefix (7 characters) to get just the raw JWT string.
    # e.g. "Bearer eyJhbGci..." → "eyJhbGci..."
    token = authorization[len("Bearer "):]

    try:
        # Step 2: Read the JWT header WITHOUT verifying anything yet.
        # The header tells us which Cognito key was used to sign this token (via kid).
        # We must know the kid before we can verify — it tells us which public key to fetch.
        # jose's get_unverified_header() decodes just the header with zero verification.
        unverified_header = jwt.get_unverified_header(token)

        # Extract kid (key ID) — a label Cognito puts in every token it issues.
        # It matches one of the kids in the JWKS, identifying which public key to use.
        kid = unverified_header.get("kid")
        if not kid:
            raise HTTPException(status_code=401, detail="Token missing kid header")

        # Look up the matching public key from the JWKS cache using the kid.
        # Returns a JWK dict e.g. { "kid": "abc123", "kty": "RSA", "n": "...", "e": "..." }
        # n and e are the actual RSA key material used for signature verification.
        public_key = _find_public_key(kid)

        # Steps 3–6: Fully verify the token in one call. jose checks ALL of:
        #   - Signature (RS256): was this token actually signed by Cognito using this public key?
        #     If tampered with, the signature won't match → JWTError
        #   - Issuer (iss): must match our Cognito pool URL → blocks tokens from other pools
        #   - Audience (aud): must match "user-service" → blocks tokens issued for other services
        #   - Expiry (exp): current time must be before exp timestamp → blocks old/stolen tokens
        # If all checks pass, jose decodes the payload and returns it as a plain Python dict.
        # If any check fails, jose raises JWTError and we catch it below.
        # Cognito access tokens carry `client_id` instead of `aud`, so we skip
        # jose's built-in aud check and verify client_id manually below.
        claims = jwt.decode(
            token,
            public_key,
            algorithms=["RS256"],
            issuer=config.COGNITO_ISSUER_URI,
            options={"verify_exp": True, "verify_aud": False},
        )

        # Verify client_id matches our app client — prevents tokens issued for
        # other Cognito app clients from being accepted by this service.
        if config.COGNITO_AUDIENCE:
            token_client_id = claims.get("client_id", "")
            if token_client_id != config.COGNITO_AUDIENCE:
                raise HTTPException(status_code=401, detail="Token client_id does not match expected audience")

        # Step 7a: Extract userId from the sub (subject) claim.
        # sub is the UUID Cognito assigned this user when they were created — never changes.
        # claims is a plain dict e.g. {"sub": "7c9e...", "cognito:groups": ["AGENT"], "exp": 123...}
        user_id: str = claims.get("sub", "")
        if not user_id:
            raise HTTPException(status_code=401, detail="Token missing sub claim")

        # Step 7b: Extract the user's role from cognito:groups.
        # Cognito adds this claim automatically based on which groups the user belongs to.
        # e.g. ["AGENT"] or ["ADMIN"] or ["ROOT_ADMIN"]
        groups: list = claims.get("cognito:groups", [])

        # Resolve the groups list into a single UserRole.
        # Picks highest privilege if multiple groups. Raises 401 if empty.
        role = _resolve_role(groups)

        # All 8 steps passed — return caller identity as a typed object.
        # FastAPI injects this as the `caller` argument in the route handler.
        return TokenClaims(userId=user_id, role=role)

    except HTTPException:
        # Re-raise our own HTTPExceptions unchanged.
        # Without this line they would be caught by `except Exception` below
        # and wrapped in a generic message, losing the original detail.
        raise

    except JWTError as e:
        # jose raises JWTError for any cryptographic failure:
        # bad signature, expired, wrong issuer, wrong audience, tampered payload, etc.
        raise HTTPException(status_code=401, detail=f"Invalid token: {e}")

    except Exception as e:
        # Catch-all for unexpected errors e.g. network failure fetching JWKS.
        # Always 401 — never expose internal error details to the caller.
        raise HTTPException(status_code=401, detail=f"Token validation failed: {e}")


def _resolve_role(groups: list) -> UserRole:
    """Pick the highest-privilege role from the Cognito groups list."""
    normalized = [g.upper() for g in groups]
    if UserRole.ROOT_ADMIN.value in normalized:
        return UserRole.ROOT_ADMIN
    if UserRole.ADMIN.value in normalized:
        return UserRole.ADMIN
    if UserRole.AGENT.value in normalized:
        return UserRole.AGENT
    raise HTTPException(status_code=401, detail="Token has no recognised role group")

# to clear jwks cache before each cache to prevent leaking
def clear_jwks_cache() -> None:
    """Used in tests to reset the cache between test cases."""
    global _jwks_cache
    _jwks_cache = None
