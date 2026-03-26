import logging
import os
import requests as http_requests
from fastapi import FastAPI, Depends, HTTPException

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s — %(message)s",
)
from fastapi.middleware.cors import CORSMiddleware
from src.models.user_schemas import (
    CreateUserRequest,
    UpdateUserRequest,
    ChangeRoleRequest,
    UserResponse,
    TokenClaims,
    LoginRequest,
    LoginResponse,
)
from src.security.jwt_validator import validate_token
from src.business import user_service
from src.repository import user_repo
from src.models.user_entity import UserStatus
from src import config

"""
acts as entry point where the app is created as well as the controller and takes care of security logic here
"""

app = FastAPI(title="User Service", version="1.0.0")

app.add_middleware(
    CORSMiddleware,
    allow_origins=config.CORS_ORIGINS,
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


def _get_simulator_token(user_id: str, role: str) -> str:
    """Calls the local cognito-simulator to get a signed JWT. Local dev only."""
    sim_url = os.environ.get("COGNITO_SIMULATOR_URL", config.COGNITO_SIMULATOR_URL)
    issuer = os.environ.get("COGNITO_ISSUER_URI", config.COGNITO_ISSUER_URI)
    resp = http_requests.get(
        f"{sim_url}/token",
        params={
            "user": user_id,
            "groups": role,
            "aud": config.COGNITO_AUDIENCE,
            "issuer": issuer,
        },
        timeout=5,
    )
    resp.raise_for_status()
    return resp.json()["access_token"]

"""
  Depends() is FastAPI's dependency injection system. Before the route
  function runs, FastAPI automatically calls validate_token(), which
  reads the Authorization header, validates the JWT, and returns a
  TokenClaims object. That object is then injected as caller.

  If validate_token raises an exception (401 for bad token), FastAPI
  stops there and never calls the route function at all. The business
  layer is never reached.

  So the flow for every request is:
  HTTP request → validate_token() runs first → if OK, route function
  runs with caller injected

  response_model=UserResponse — FastAPI serialises the return value
  to JSON using this schema, and strips any fields not in UserResponse
  (e.g. ttl)
"""

@app.post("/api/auth", response_model=LoginResponse)
def authenticate(body: LoginRequest) -> LoginResponse:
    """
    Local dev login endpoint. Looks up the user by email in DynamoDB and
    returns a signed JWT from the cognito-simulator.

    Production: login goes through Cognito OAuth2 directly — this endpoint
    is not deployed or used in production.
    """
    user = user_repo.get_by_email(body.email)
    if not user:
        raise HTTPException(status_code=401, detail="Invalid email or password")
    if user.status == UserStatus.DISABLED:
        raise HTTPException(status_code=403, detail="Account is disabled")
    try:
        token = _get_simulator_token(user.userId, user.role.value)
    except Exception:
        raise HTTPException(status_code=503, detail="Auth service unavailable")
    return LoginResponse(token=token, user=UserResponse.from_user(user))


@app.post("/users", status_code=201, response_model=UserResponse)
def create_user(
    body: CreateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.create_user(body, caller)


@app.get("/users", response_model=list[UserResponse])
def list_users(
    caller: TokenClaims = Depends(validate_token),
) -> list[UserResponse]:
    return user_service.list_users(caller)


@app.get("/users/{user_id}", response_model=UserResponse)
def get_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.get_user(user_id, caller)


@app.put("/users/{user_id}", response_model=UserResponse)
def update_user(
    user_id: str,
    body: UpdateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.update_user(user_id, body, caller)


@app.put("/users/{user_id}/role", response_model=UserResponse)
def change_role(
    user_id: str,
    body: ChangeRoleRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.change_role(user_id, body, caller)


@app.put("/users/{user_id}/disable", response_model=UserResponse)
def disable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.disable_user(user_id, caller)


@app.put("/users/{user_id}/enable", response_model=UserResponse)
def enable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.enable_user(user_id, caller)


@app.delete("/users/{user_id}", status_code=204)
def delete_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.delete_user(user_id, caller)


@app.post("/users/{user_id}/reset-password", status_code=204)
def reset_password(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.reset_password(user_id, caller)
