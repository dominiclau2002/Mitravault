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
    ErrorResponse,
)
from src.security.jwt_validator import validate_token
from src.business import user_service
from src import config

"""
acts as entry point where the app is created as well as the controller and takes care of security logic here
"""

_ERR = {
    401: {"model": ErrorResponse, "description": "Invalid or missing JWT"},
    403: {"model": ErrorResponse, "description": "Insufficient permissions"},
}
_ERR_404 = {**_ERR, 404: {"model": ErrorResponse, "description": "User not found"}}

app = FastAPI(
    title="User Service",
    version="1.0.0",
    description=(
        "Scrooge Global Bank — CRM staff management API. "
        "Manages admin and agent accounts: creation, update, role assignment, "
        "enable/disable, and password reset. All endpoints require a Bearer JWT "
        "issued by AWS Cognito."
    ),
    openapi_tags=[
        {
            "name": "users",
            "description": "Create, read, update, and delete CRM staff accounts (admins and agents).",
        },
        {
            "name": "health",
            "description": "Service liveness check — no authentication required.",
        },
    ],
)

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

@app.get(
    "/api/v1/users/health",
    tags=["health"],
    summary="Health check",
    response_model=dict,
)
def health_check():
    return {"status": "ok"}


@app.post(
    "/api/v1/users",
    status_code=201,
    response_model=UserResponse,
    tags=["users"],
    summary="Create a new user",
    description=(
        "Creates a CRM staff account in DynamoDB and Cognito. "
        "ROOT_ADMIN callers may create ADMINs only; ADMIN callers may create AGENTs only. "
        "In production, Cognito sends the invite email directly to the new user's email "
        "address with first-login password setup instructions."
    ),
    responses={
        **_ERR,
        409: {"model": ErrorResponse, "description": "Email already in use"},
    },
)
def create_user(
    body: CreateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.create_user(body, caller)


@app.get(
    "/api/v1/users",
    response_model=list[UserResponse],
    tags=["users"],
    summary="List users",
    description=(
        "Returns the users visible to the caller. "
        "ROOT_ADMIN sees ADMINs only; ADMIN sees AGENTs only. "
        "AGENTs cannot call this endpoint."
    ),
    responses=_ERR,
)
def list_users(
    caller: TokenClaims = Depends(validate_token),
) -> list[UserResponse]:
    return user_service.list_users(caller)


@app.get(
    "/api/v1/users/managed-agent-ids",
    response_model=ManagedAgentIdsResponse,
    tags=["users"],
    summary="List agent IDs managed by the calling admin",
    description="Returns the IDs of all agents created by the authenticated ADMIN. ADMIN role required.",
    responses=_ERR,
)
def list_managed_agent_ids(
    caller: TokenClaims = Depends(validate_token),
) -> ManagedAgentIdsResponse:
    return user_service.list_managed_agent_ids(caller)


@app.get(
    "/api/v1/users/{user_id}",
    response_model=UserResponse,
    tags=["users"],
    summary="Get a user by ID",
    description=(
        "Fetches a single user profile. "
        "AGENTs may only retrieve their own profile. "
        "ADMINs may not view ROOT_ADMIN."
    ),
    responses=_ERR_404,
)
def get_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.get_user(user_id, caller)


@app.put(
    "/api/v1/users/{user_id}",
    response_model=UserResponse,
    tags=["users"],
    summary="Update a user's name",
    description="Updates firstName and/or lastName. Role and status changes have dedicated endpoints. ADMIN or ROOT_ADMIN required.",
    responses=_ERR_404,
)
def update_user(
    user_id: str,
    body: UpdateUserRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.update_user(user_id, body, caller)


@app.put(
    "/api/v1/users/{user_id}/role",
    response_model=UserResponse,
    tags=["users"],
    summary="Change a user's role",
    description="Moves the user between Cognito groups and updates DynamoDB. ROOT_ADMIN only. Cannot assign ROOT_ADMIN role.",
    responses=_ERR_404,
)
def change_role(
    user_id: str,
    body: ChangeRoleRequest,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.change_role(user_id, body, caller)


@app.put(
    "/api/v1/users/{user_id}/disable",
    response_model=UserResponse,
    tags=["users"],
    summary="Disable a user",
    description=(
        "Disables the user in Cognito (blocks new logins) and marks them DISABLED in DynamoDB. "
        "If the target is an AGENT, publishes a reassignment event so the client service "
        "redistributes their clients. ROOT_ADMIN cannot be disabled."
    ),
    responses=_ERR_404,
)
def disable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.disable_user(user_id, caller)


@app.put(
    "/api/v1/users/{user_id}/enable",
    response_model=UserResponse,
    tags=["users"],
    summary="Re-enable a disabled user",
    description="Re-allows Cognito logins and marks the user ACTIVE in DynamoDB. ADMIN or ROOT_ADMIN required.",
    responses=_ERR_404,
)
def enable_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> UserResponse:
    return user_service.enable_user(user_id, caller)


@app.delete(
    "/api/v1/users/{user_id}",
    status_code=204,
    tags=["users"],
    summary="Delete a user",
    description="Permanently removes the user from Cognito and DynamoDB. ROOT_ADMIN cannot be deleted. ADMIN or ROOT_ADMIN required.",
    responses=_ERR_404,
)
def delete_user(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.delete_user(user_id, caller)


@app.post(
    "/api/v1/users/{user_id}/reset-password",
    status_code=204,
    tags=["users"],
    summary="Reset a user's password",
    description=(
        "Triggers a Cognito password reset. In production, sends a reset email via Cognito. "
        "In local dev, sets a new temporary password directly. ADMIN or ROOT_ADMIN required."
    ),
    responses=_ERR_404,
)
def reset_password(
    user_id: str,
    caller: TokenClaims = Depends(validate_token),
) -> None:
    user_service.reset_password(user_id, caller)
