import os
import logging
import boto3
from boto3.dynamodb.conditions import Key, Attr
from botocore.exceptions import ClientError
from typing import Optional
from src.models.user_entity import User, UserRole, UserStatus
from src import config

_log = logging.getLogger(__name__)


class DataIntegrityError(Exception):
    """Raised when a stored user record is malformed and cannot be mapped safely."""


def _get_table():  # type: ignore[return]
    # Read endpoint from env at call time (not from cached config module) so
    # unit tests can override DYNAMODB_ENDPOINT='' to force moto interception.
    endpoint = os.environ.get("DYNAMODB_ENDPOINT", "")
    dynamodb = boto3.resource(
        "dynamodb",
        region_name=config.AWS_REGION,
        endpoint_url=endpoint if endpoint else None,
    )
    return dynamodb.Table(config.DYNAMODB_TABLE_NAME)

# convert python object to dynamodb dict format
def _to_item(user: User) -> dict:
    item = {
        "userId": user.userId,
        "email": user.email,
        "firstName": user.firstName,
        "lastName": user.lastName,
        "role": user.role.value,
        "status": user.status.value,
        "createdAt": user.createdAt,
        "updatedAt": user.updatedAt,
    }
    if user.createdByUserId:
        item["createdByUserId"] = user.createdByUserId
    return item


def _from_item(item: dict) -> User:
    user_id_raw = item.get("userId")
    email_raw = item.get("email")
    role_raw = item.get("role")
    status_raw = item.get("status")
    ttl_raw = item.get("ttl")

    user_id = str(user_id_raw or "").strip()
    email = str(email_raw or "").strip()
    if not user_id:
        raise DataIntegrityError("Malformed user record: missing required field 'userId'")
    if not email:
        raise DataIntegrityError(f"Malformed user record userId={user_id}: missing required field 'email'")

    try:
        role = UserRole(str(role_raw))
    except (ValueError, TypeError):
        raise DataIntegrityError(
            f"Malformed user record userId={user_id}: invalid required field 'role' value={role_raw!r}"
        )

    try:
        status = UserStatus(str(status_raw))
    except (ValueError, TypeError):
        raise DataIntegrityError(
            f"Malformed user record userId={user_id}: invalid required field 'status' value={status_raw!r}"
        )

    try:
        ttl = int(ttl_raw)
    except (ValueError, TypeError):
        ttl = 0

    created_at = str(item.get("createdAt", ""))
    updated_at = str(item.get("updatedAt", created_at))

    return User(
        userId=user_id,
        email=email,
        firstName=str(item.get("firstName", "")),
        lastName=str(item.get("lastName", "")),
        role=role,
        status=status,
        createdAt=created_at,
        updatedAt=updated_at,
        ttl=ttl,
        createdByUserId=item.get("createdByUserId"),
    )


def create(user: User) -> User:
    table = _get_table()
    table.put_item(Item=_to_item(user))
    return user


def get_by_id(user_id: str) -> Optional[User]:
    table = _get_table()
    result = table.get_item(Key={"userId": user_id})
    item = result.get("Item")
    if not item:
        return None
    try:
        return _from_item(item)
    except DataIntegrityError as exc:
        _log.error("Data integrity error in get_by_id user_id=%s: %s", user_id, exc)
        raise


def get_by_email(email: str) -> Optional[User]:
    table = _get_table()
    result = table.query(
        IndexName="EmailIndex",
        KeyConditionExpression=Key("email").eq(email),
        Limit=1,
    )
    items = result.get("Items", [])
    if not items:
        return None
    try:
        return _from_item(items[0])
    except DataIntegrityError as exc:
        _log.error("Data integrity error in get_by_email email=%s: %s", email, exc)
        raise


def get_all() -> list[User]:
    table = _get_table()
    result = table.scan()
    users: list[User] = []
    for idx, item in enumerate(result.get("Items", [])):
        try:
            users.append(_from_item(item))
        except DataIntegrityError as exc:
            _log.error("Data integrity error in get_all at index=%d: %s", idx, exc)
            raise
    return users


def update(user_id: str, updates: dict) -> Optional[User]:
    """
    updates: dict of field -> value (only firstName, lastName, role, status, updatedAt accepted).
    Returns the updated User, or None if not found.
    """
    if not updates:
        return get_by_id(user_id)

    table = _get_table()
    set_expressions = []
    attr_names: dict = {}
    attr_values: dict = {}

    for i, (key, value) in enumerate(updates.items()):
        placeholder = f"#f{i}"
        value_placeholder = f":v{i}"
        set_expressions.append(f"{placeholder} = {value_placeholder}")
        attr_names[placeholder] = key
        attr_values[value_placeholder] = value

    result = table.update_item(
        Key={"userId": user_id},
        UpdateExpression="SET " + ", ".join(set_expressions),
        ExpressionAttributeNames=attr_names,
        ExpressionAttributeValues=attr_values,
        ConditionExpression="attribute_exists(userId)",
        ReturnValues="ALL_NEW",
    )
    try:
        return _from_item(result["Attributes"])
    except DataIntegrityError as exc:
        _log.error("Data integrity error after update user_id=%s: %s", user_id, exc)
        raise


def get_active_agents() -> list[User]:
    """Returns all users with role=AGENT and status=ACTIVE."""
    table = _get_table()
    result = table.scan(
        FilterExpression=Attr("role").eq(UserRole.AGENT.value) & Attr("status").eq(UserStatus.ACTIVE.value)
    )
    users: list[User] = []
    for idx, item in enumerate(result.get("Items", [])):
        try:
            users.append(_from_item(item))
        except DataIntegrityError as exc:
            _log.error("Data integrity error in get_active_agents at index=%d: %s", idx, exc)
            raise
    return users


def list_agent_ids_created_by(admin_user_id: str) -> list[str]:
    """Returns userIds of AGENT users created by the given admin (createdByUserId)."""
    table = _get_table()
    client = table.meta.client
    paginator = client.get_paginator("scan")
    fe = Attr("role").eq(UserRole.AGENT.value) & Attr("createdByUserId").eq(admin_user_id)
    out: list[str] = []
    seen: set[str] = set()
    for page in paginator.paginate(
        TableName=table.name,
        FilterExpression=fe,
        ProjectionExpression="userId",
    ):
        for item in page.get("Items", []):
            uid = item.get("userId")
            if uid and uid not in seen:
                seen.add(str(uid))
                out.append(str(uid))
    return out


def delete(user_id: str) -> bool:
    """Returns True if the item existed and was deleted, False if not found."""
    table = _get_table()
    try:
        result = table.delete_item(
            Key={"userId": user_id},
            ConditionExpression="attribute_exists(userId)", # dynamodb throws ConditionalCheckFailedException(below) if doesnt exist/error out
            ReturnValues="ALL_OLD", # return the items after deleting
        )
        return bool(result.get("Attributes"))
    except ClientError as e:
        if e.response["Error"]["Code"] == "ConditionalCheckFailedException":
            return False
        raise
