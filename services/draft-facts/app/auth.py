"""Checks Keycloak access tokens."""
from collections.abc import Callable
from dataclasses import dataclass

import jwt
from fastapi import HTTPException


@dataclass(frozen=True)
class User:
    id: str
    token: str


def keycloak_keys(issuer: str) -> Callable[[str], object]:
    client = jwt.PyJWKClient(f"{issuer}/protocol/openid-connect/certs")
    return lambda token: client.get_signing_key_from_jwt(token).key


class ClinicianOnly:
    def __init__(self, issuer: str, key_for: Callable[[str], object]):
        self.issuer = issuer
        self.key_for = key_for

    def __call__(self, authorization: str | None) -> User:
        if not authorization or not authorization.startswith("Bearer "):
            raise HTTPException(401)
        token = authorization.removeprefix("Bearer ")
        try:
            claims = jwt.decode(token, self.key_for(token), algorithms=["RS256"], issuer=self.issuer,
                                options={"require": ["exp", "iss", "sub"], "verify_aud": False})
        except jwt.PyJWTError:
            raise HTTPException(401) from None
        if "clinician" not in claims.get("realm_access", {}).get("roles", []):
            raise HTTPException(403)
        return User(claims["sub"], token)
