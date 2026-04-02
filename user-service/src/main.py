import logging
from fastapi import FastAPI, Depends
from fastapi.middleware.cors import CORSMiddleware

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s — %(message)s",
)
from src.models.user_schemas import (
    CreateUserRequest,
    UpdateUserRequest,
    ChangeRoleRequest,
    UserResponse,
    ManagedAgentIdsResponse,
    TokenClaims,
)
from src.security.jwt_validator import validate_token
from src.business import user_service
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



"""
  Depends() is FastAPI's dependency injection system. Before the route
  function runs, FastAPI automatically calls validate_token(), which
  reads the Authorization header, validates the JWT, and returns a
  TokenClaims object. That object is then injected as caller.
"""

@app.get("/api/users/health")
def health_check():
    return {"status": "ok"}


@app.post("/api/users", status_code=201, response_model=UserResponse)
def create_user(
    body: CreateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.create_user(body, caller)


@app.get("/api/users", response_model=list[UserResponse])
def list_users(
    caller: TokenClaims = Depends(validate_token),
) -> list[UserResponse]:
    return user_service.list_users(caller)


@app.get("/api/users/managed-agent-ids", response_model=ManagedAgentIdsResponse)
def list_managed_agent_ids(
    caller: TokenClaims = Depends(validate_token),
) -> ManagedAgentIdsResponse:
    return user_service.list_managed_agent_ids(caller)


@app.get("/api/users/{user_id}", response_model=UserResponse)
def get_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.get_user(user_id, caller)


@app.put("/api/users/{user_id}", response_model=UserResponse)
def update_user(
    user_id: str,
    body: UpdateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.update_user(user_id, body, caller)


@app.put("/api/users/{user_id}/role", response_model=UserResponse)
def change_role(
    user_id: str,
    body: ChangeRoleRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.change_role(user_id, body, caller)


@app.put("/api/users/{user_id}/disable", response_model=UserResponse)
def disable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.disable_user(user_id, caller)


@app.put("/api/users/{user_id}/enable", response_model=UserResponse)
def enable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.enable_user(user_id, caller)


@app.delete("/api/users/{user_id}", status_code=204)
def delete_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.delete_user(user_id, caller)


@app.post("/api/users/{user_id}/reset-password", status_code=204)
def reset_password(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.reset_password(user_id, caller)
