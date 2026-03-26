"""
JWT validator tests.

Uses RSA key pair generated in-process (no external services needed).
The cognito-simulator's JWKS endpoint is mocked via monkeypatch.
"""
import os
import time
import base64
import pytest
from unittest.mock import patch, MagicMock
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.backends import default_backend
from jose import jwt
from src.security import jwt_validator
from src.models.user_entity import UserRole

# Read from env so tests work both locally and inside Docker
_ISSUER = os.environ.get("COGNITO_ISSUER_URI", "http://localhost:9999")
_AUDIENCE = os.environ.get("COGNITO_AUDIENCE", "user-service")


# ── Key generation ────────────────────────────────────────────────────────────

def _generate_rsa_key():
    return rsa.generate_private_key(
        public_exponent=65537,
        key_size=2048,
        backend=default_backend(),
    )


def _int_to_base64url(n: int) -> str:
    length = (n.bit_length() + 7) // 8
    return base64.urlsafe_b64encode(n.to_bytes(length, "big")).rstrip(b"=").decode()


def _private_key_to_jwk(private_key, kid: str = "test-kid") -> dict:
    pub = private_key.public_key()
    pub_numbers = pub.public_numbers()
    return {
        "kty": "RSA",
        "use": "sig",
        "alg": "RS256",
        "kid": kid,
        "n": _int_to_base64url(pub_numbers.n),
        "e": _int_to_base64url(pub_numbers.e),
    }


# ── Token factory ─────────────────────────────────────────────────────────────

def _make_token(
    private_key,
    kid: str = "test-kid",
    sub: str = "user-123",
    groups: list | None = None,
    audience: str | None = None,
    issuer: str | None = None,
    exp_offset: int = 3600,
) -> str:
    audience = audience or _AUDIENCE
    issuer = issuer or _ISSUER
    from cryptography.hazmat.primitives.serialization import Encoding, PrivateFormat, NoEncryption
    pem = private_key.private_bytes(Encoding.PEM, PrivateFormat.TraditionalOpenSSL, NoEncryption())
    payload = {
        "sub": sub,
        "cognito:groups": groups if groups is not None else ["AGENT"],
        "client_id": audience,  # Cognito access tokens use client_id, not aud
        "iss": issuer,
        "exp": int(time.time()) + exp_offset,
        "iat": int(time.time()),
    }
    return jwt.encode(payload, pem, algorithm="RS256", headers={"kid": kid})


# ── Fixtures ──────────────────────────────────────────────────────────────────

@pytest.fixture(autouse=True)
def reset_jwks_cache():
    jwt_validator.clear_jwks_cache()
    yield
    jwt_validator.clear_jwks_cache()


@pytest.fixture
def rsa_key():
    return _generate_rsa_key()


@pytest.fixture
def mock_jwks(rsa_key):
    """Patches requests.get to return a fake JWKS containing our test key."""
    jwk_entry = _private_key_to_jwk(rsa_key)
    jwks_response = {"keys": [jwk_entry]}

    mock_resp = MagicMock()
    mock_resp.json.return_value = jwks_response
    mock_resp.raise_for_status.return_value = None

    with patch("src.security.jwt_validator.requests.get", return_value=mock_resp):
        yield rsa_key


# ── Tests ─────────────────────────────────────────────────────────────────────

def test_valid_token_agent(mock_jwks) -> None:
    token = _make_token(mock_jwks, groups=["AGENT"])
    claims = jwt_validator.validate_token(f"Bearer {token}")
    assert claims.userId == "user-123"
    assert claims.role == UserRole.AGENT


def test_valid_token_admin(mock_jwks) -> None:
    token = _make_token(mock_jwks, groups=["ADMIN"])
    claims = jwt_validator.validate_token(f"Bearer {token}")
    assert claims.role == UserRole.ADMIN


def test_valid_token_root_admin(mock_jwks) -> None:
    token = _make_token(mock_jwks, groups=["ROOT_ADMIN"])
    claims = jwt_validator.validate_token(f"Bearer {token}")
    assert claims.role == UserRole.ROOT_ADMIN


def test_missing_authorization_header(mock_jwks) -> None:
    from fastapi import HTTPException
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(None)
    assert exc.value.status_code == 401


def test_expired_token(mock_jwks) -> None:
    from fastapi import HTTPException
    token = _make_token(mock_jwks, exp_offset=-10)  # expired 10s ago
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(f"Bearer {token}")
    assert exc.value.status_code == 401


def test_wrong_audience(mock_jwks) -> None:
    from fastapi import HTTPException
    token = _make_token(mock_jwks, audience="wrong-audience-xyz")
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(f"Bearer {token}")
    assert exc.value.status_code == 401


def test_wrong_issuer(mock_jwks) -> None:
    from fastapi import HTTPException
    token = _make_token(mock_jwks, issuer="http://evil-issuer.example.com")
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(f"Bearer {token}")
    assert exc.value.status_code == 401


def test_tampered_token(mock_jwks) -> None:
    from fastapi import HTTPException
    import json
    token = _make_token(mock_jwks)
    # Change the payload while keeping the original signature.
    # The signature was computed over the original payload, so jose must reject it.
    parts = token.split(".")
    decoded = json.loads(base64.urlsafe_b64decode(parts[1] + "=="))
    decoded["sub"] = "hacked-user-id"
    parts[1] = base64.urlsafe_b64encode(json.dumps(decoded).encode()).rstrip(b"=").decode()
    tampered = ".".join(parts)
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(f"Bearer {tampered}")
    assert exc.value.status_code == 401


def test_no_role_group(mock_jwks) -> None:
    from fastapi import HTTPException
    token = _make_token(mock_jwks, groups=[])
    with pytest.raises(HTTPException) as exc:
        jwt_validator.validate_token(f"Bearer {token}")
    assert exc.value.status_code == 401
