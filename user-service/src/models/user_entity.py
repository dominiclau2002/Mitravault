from enum import Enum
from typing import Optional

from pydantic import BaseModel


class UserRole(str, Enum):
    ROOT_ADMIN = "ROOT_ADMIN"
    ADMIN = "ADMIN"
    AGENT = "AGENT"


class UserStatus(str, Enum):
    ACTIVE = "ACTIVE"
    DISABLED = "DISABLED"  # soft-block: staff off-boarded but data kept (not a GDPR Art.17 deletion request)


"""
inheriting from basemodel allows for validation rules:
Without BaseModel — no validation, anything goes
  class User:
      pass
  u = User()
  u.role = "SUPERADMIN"  # silently accepted, wrong value

With BaseModel — Pydantic validates on creation on any field errors
  class User(BaseModel):
      role: UserRole

  User(role="SUPERADMIN")  # raises ValidationError immediately
  User(role="ADMIN")       # works
"""
class User(BaseModel):
    """
    DB entity — maps 1:1 with a DynamoDB item.
    Only user_repo.py should construct or consume this directly.
    All other layers work with schemas (user_schemas.py).
    """
    userId: str
    email: str
    firstName: str
    lastName: str
    role: UserRole
    status: UserStatus
    createdAt: str      # ISO 8601
    updatedAt: str      # ISO 8601
    ttl: int            # Unix epoch — GDPR Article 5 retention (auto-deleted by DynamoDB TTL)
    # Cognito sub of ROOT_ADMIN/ADMIN who created this user via API (agents scoped to their creator).
    createdByUserId: Optional[str] = None
