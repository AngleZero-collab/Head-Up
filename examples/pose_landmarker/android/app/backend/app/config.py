from functools import lru_cache

from pydantic import EmailStr, Field, TypeAdapter, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    cloud_mode: bool = Field(default=False, alias="HEADUP_CLOUD")
    database_url: str = Field(alias="DATABASE_URL")
    secret_key: str = Field(alias="SECRET_KEY")
    backup_encryption_key: str | None = Field(default=None, alias="BACKUP_ENCRYPTION_KEY", min_length=32, repr=False)
    access_token_expire_minutes: int = Field(default=30, alias="ACCESS_TOKEN_EXPIRE_MINUTES")
    allowed_origins: str = Field(default="", alias="ALLOWED_ORIGINS")
    admin_email: str | None = Field(default=None, alias="ADMIN_EMAIL")
    admin_password: str | None = Field(default=None, alias="ADMIN_PASSWORD")
    admin_subscription_tier: str = Field(default="admin", alias="ADMIN_SUBSCRIPTION_TIER")
    apk_download_url: str | None = Field(default=None, alias="APK_DOWNLOAD_URL")
    smtp_host: str | None = Field(default=None, alias="SMTP_HOST")
    smtp_port: int = Field(default=587, ge=1, le=65535, alias="SMTP_PORT")
    smtp_username: str | None = Field(default=None, alias="SMTP_USERNAME")
    smtp_password: str | None = Field(default=None, alias="SMTP_PASSWORD", repr=False)
    smtp_from: str | None = Field(default=None, alias="SMTP_FROM")
    smtp_ssl: bool = Field(default=False, alias="SMTP_SSL")
    jwt_algorithm: str = "HS256"

    @field_validator("database_url", mode="before")
    @classmethod
    def async_postgres(cls, value):
        if isinstance(value, str) and value.startswith(("postgres://", "postgresql://")):
            return "postgresql+asyncpg://" + value.split("://", 1)[1]
        return value

    @model_validator(mode="after")
    def validate_cloud(self):
        if not self.cloud_mode:
            return self
        if not self.database_url.startswith("postgresql+asyncpg://"):
            raise ValueError("Cloud mode requires persistent PostgreSQL")
        if (len(self.secret_key) < 32 or not self.backup_encryption_key
                or self.secret_key == self.backup_encryption_key or self.jwt_algorithm != "HS256"):
            raise ValueError("Configure separate strong authentication and backup secrets")
        if not self.smtp_host or not self.smtp_from or not self.smtp_username or not self.smtp_password:
            raise ValueError("Configure SMTP in cloud mode")
        TypeAdapter(EmailStr).validate_python(self.smtp_from)
        if self.admin_email or self.admin_password:
            if not self.admin_password or not 12 <= len(self.admin_password) <= 128:
                raise ValueError("Configure a strong initial admin password")
            TypeAdapter(EmailStr).validate_python(self.admin_email)
        if any(not origin.startswith("https://") for origin in self.cors_origins):
            raise ValueError("Specify exact HTTPS origins or use same origin")
        return self

    model_config = SettingsConfigDict(env_file=".env", extra="ignore", hide_input_in_errors=True)

    @property
    def cors_origins(self) -> list[str]:
        return [origin.strip() for origin in self.allowed_origins.split(",") if origin.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()
