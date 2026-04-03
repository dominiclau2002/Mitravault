from typing import Optional, Annotated
from pydantic import BaseModel, field_validator, ConfigDict, StringConstraints
from src.models.user_entity import UserRole, UserStatus, User


"""
API schemas — define the shape of HTTP request bodies and response payloads.
FastAPI reads these type annotations and automatically:
  - parses incoming JSON into the correct schema
  - returns HTTP 422 if a required field is missing or a value is invalid
  - generates OpenAPI docs showing exactly what each endpoint expects/returns
"""


NonEmptyStrictStr = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, strict=True)]


class CreateUserRequest(BaseModel):
    """
    Shape of the JSON body for POST /users.
    Frontend must send: email, firstName, lastName, role.
    ROOT_ADMIN cannot be created via API — it is seeded once via script.
    """
    model_config = ConfigDict(extra="forbid")

    email: NonEmptyStrictStr
    firstName: NonEmptyStrictStr
    lastName: NonEmptyStrictStr
    role: UserRole

    # run the custom validator on the role field after Pydantic's built-in type check.
    # @classmethod required by Pydantic v2 — validators run before an instance exists.
    # cls = the class itself, v = the value being validated.
    @field_validator("role")
    @classmethod
    def role_not_root_admin(cls, v: UserRole) -> UserRole:
        if v == UserRole.ROOT_ADMIN:
            raise ValueError("ROOT_ADMIN cannot be created via API")
        return v


class UpdateUserRequest(BaseModel):
    """
    Shape of the JSON body for PUT /users/{id}.
    Only name fields are updatable — role and status have dedicated endpoints.
    Both fields are Optional: caller can update one or both.
    """
    firstName: Optional[str] = None
    lastName: Optional[str] = None


class ChangeRoleRequest(BaseModel):
    """Shape of the JSON body for PUT /users/{id}/role."""
    role: UserRole

    @field_validator("role")
    @classmethod
    def role_not_root_admin(cls, v: UserRole) -> UserRole:
        if v == UserRole.ROOT_ADMIN:
            raise ValueError("Cannot assign ROOT_ADMIN role via API")
        return v


class UserResponse(BaseModel):
    """
    API response shape — what callers receive back.
    Excludes ttl (internal DynamoDB field, not relevant to the frontend).
    """
    userId: str
    email: str
    firstName: str
    lastName: str
    role: UserRole
    status: UserStatus
    createdAt: str
    updatedAt: str
    createdByUserId: Optional[str] = None

    @classmethod
    def from_user(cls, user: User) -> "UserResponse":
        """Convert a DB entity into an API response."""
        return cls(
            userId=user.userId,
            email=user.email,
            firstName=user.firstName,
            lastName=user.lastName,
            role=user.role,
            status=user.status,
            createdAt=user.createdAt,
            updatedAt=user.updatedAt,
            createdByUserId=user.createdByUserId,
        )


class ManagedAgentIdsResponse(BaseModel):
    """GET /api/users/managed-agent-ids — agents created by the calling ADMIN."""
    agentIds: list[str]


class TokenClaims(BaseModel):
    """
    Returned by jwt_validator after successful token validation.
    Passed as the `caller` argument to every business layer function
    so routes never pass raw dicts around.
    """
    userId: str
    role: UserRole


class ErrorResponse(BaseModel):
    """Standard error shape returned by the API on 4xx/5xx responses."""
    detail: str


