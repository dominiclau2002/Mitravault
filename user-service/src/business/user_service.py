import uuid
from datetime import datetime, timezone, timedelta
from fastapi import HTTPException
from src.models.user_entity import User, UserRole, UserStatus
from src.models.user_schemas import (
    CreateUserRequest,
    UpdateUserRequest,
    ChangeRoleRequest,
    UserResponse,
    TokenClaims,
)
from src.repository import user_repo
"""
file imports from models and repository to perform the business logic
"""

# GDPR Article 5: retain user profiles for 2 years
_RETENTION_YEARS = 2

# reutrns current UTC time as ISO 8601 string eg. "2025-03-12T10:30:00+00:00"
def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()

# returns time to live(expiry date) that is 2 years from now as an integer. This gets stored in db's ttl field
# dynamo will auto delete this itme when that timestamp passes(gdpr art 5)
def _ttl() -> int:
    expiry = datetime.now(timezone.utc) + timedelta(days=365 * _RETENTION_YEARS)
    return int(expiry.timestamp())

# checks if caller has the required role. raises exception if doesn't
def _require_roles(caller: TokenClaims, *allowed: UserRole) -> None:
    if caller.role not in allowed:
        raise HTTPException(status_code=403, detail="Insufficient permissions")

# fetches a user if found else raise 404. logic used everywhere so abstract out for reusability
def _get_or_404(user_id: str) -> User:
    user = user_repo.get_by_id(user_id)
    if not user:
        raise HTTPException(status_code=404, detail="User not found")
    return user


def _guard_root_admin(target: User, action: str) -> None:
    """Prevent any mutation on the ROOT_ADMIN account such as changing its role etc"""
    if target.role == UserRole.ROOT_ADMIN:
        raise HTTPException(status_code=403, detail=f"Cannot {action} ROOT_ADMIN")


def create_user(body: CreateUserRequest, caller: TokenClaims) -> UserResponse:
    _require_roles(caller, UserRole.ROOT_ADMIN, UserRole.ADMIN)

    # ADMIN can only create AGENTs — only ROOT_ADMIN can create ADMINs or ROOT_ADMINs
    if caller.role == UserRole.ADMIN and body.role != UserRole.AGENT:
        raise HTTPException(status_code=403, detail="Admins can only create agents")

    if user_repo.get_by_email(body.email):
        raise HTTPException(status_code=409, detail="Email already in use")

    now = _now_iso()
    user = User(
        userId=str(uuid.uuid4()),
        email=body.email,
        firstName=body.firstName,
        lastName=body.lastName,
        role=body.role,
        status=UserStatus.ACTIVE,
        createdAt=now,
        updatedAt=now,
        ttl=_ttl(),
    )
    user_repo.create(user)
    return UserResponse.from_user(user)


def get_user(user_id: str, caller: TokenClaims) -> UserResponse:
    user = _get_or_404(user_id)

    if caller.role == UserRole.AGENT and caller.userId != user_id:
        # Agents can only view their own profile
        raise HTTPException(status_code=403, detail="Agents can only view their own profile")
    if caller.role == UserRole.ADMIN and user.role == UserRole.ROOT_ADMIN:
        # Admins cannot view ROOT_ADMIN profile
        raise HTTPException(status_code=403, detail="Insufficient permissions")

    return UserResponse.from_user(user)


def list_users(caller: TokenClaims) -> list[UserResponse]:
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    users = user_repo.get_all()
    return [UserResponse.from_user(u) for u in users] # change the dynamodb obj to python obj for each user


def update_user(user_id: str, body: UpdateUserRequest, caller: TokenClaims) -> UserResponse:
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    _get_or_404(user_id)  # 404 check

    updates: dict = {"updatedAt": _now_iso()}
    if body.firstName is not None:
        updates["firstName"] = body.firstName
    if body.lastName is not None:
        updates["lastName"] = body.lastName

    updated = user_repo.update(user_id, updates)
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def change_role(user_id: str, body: ChangeRoleRequest, caller: TokenClaims) -> UserResponse:
    _require_roles(caller, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_root_admin(target, "change the role of")

    updates = {"role": body.role.value, "updatedAt": _now_iso()}
    updated = user_repo.update(user_id, updates)
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def disable_user(user_id: str, caller: TokenClaims) -> UserResponse:
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_root_admin(target, "disable")

    updates = {"status": UserStatus.DISABLED.value, "updatedAt": _now_iso()}
    updated = user_repo.update(user_id, updates)
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def enable_user(user_id: str, caller: TokenClaims) -> UserResponse:
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    _get_or_404(user_id)

    updates = {"status": UserStatus.ACTIVE.value, "updatedAt": _now_iso()}
    updated = user_repo.update(user_id, updates)
    if not updated:
        raise HTTPException(status_code=404, detail="User not found")
    return UserResponse.from_user(updated)


def delete_user(user_id: str, caller: TokenClaims) -> None:
    _require_roles(caller, UserRole.ADMIN, UserRole.ROOT_ADMIN)
    target = _get_or_404(user_id)
    _guard_root_admin(target, "delete")

    deleted = user_repo.delete(user_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="User not found")
