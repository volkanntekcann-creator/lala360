import hmac
from contextlib import asynccontextmanager
import os
import uuid
from datetime import datetime, timezone
from typing import Generator

from fastapi import Depends, FastAPI, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import BaseModel, ConfigDict, Field, field_validator
from sqlalchemy import DateTime, String, Text, create_engine, select
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker
from sqlalchemy.pool import StaticPool


class Base(DeclarativeBase):
    pass


class Memory(Base):
    __tablename__ = "memories"

    id: Mapped[str] = mapped_column(String(36), primary_key=True, default=lambda: str(uuid.uuid4()))
    user_id: Mapped[str] = mapped_column(String(128), index=True, nullable=False)
    content: Mapped[str] = mapped_column(Text, nullable=False)
    type: Mapped[str] = mapped_column(String(40), nullable=False, default="manual")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


class MemoryCreate(BaseModel):
    content: str = Field(min_length=1, max_length=5000)
    type: str = Field(default="manual", min_length=1, max_length=40)

    @field_validator("content")
    @classmethod
    def content_must_not_be_blank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("content must not be blank")
        return value.strip()


class MemoryUpdate(BaseModel):
    content: str = Field(min_length=1, max_length=5000)
    type: str = Field(default="manual", min_length=1, max_length=40)

    @field_validator("content")
    @classmethod
    def content_must_not_be_blank(cls, value: str) -> str:
        if not value.strip():
            raise ValueError("content must not be blank")
        return value.strip()


class MemoryRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)
    id: str
    content: str
    type: str
    created_at: datetime
    updated_at: datetime


security = HTTPBearer(auto_error=False)


def create_app(database_url: str | None = None, api_token: str | None = None,
               user_id: str | None = None, engine_override=None) -> FastAPI:
    token = api_token if api_token is not None else os.getenv("LALA_MEMORY_API_TOKEN")
    owner_id = user_id or os.getenv("LALA_MEMORY_USER_ID", "default")
    db_url = database_url or os.getenv("DATABASE_URL")
    if engine_override is not None:
        engine = engine_override
    elif db_url:
        # Railway/Render commonly provide postgres://; SQLAlchemy expects postgresql+psycopg://.
        if db_url.startswith("postgres://"):
            db_url = "postgresql+psycopg://" + db_url[len("postgres://"):]
        elif db_url.startswith("postgresql://"):
            db_url = "postgresql+psycopg://" + db_url[len("postgresql://"):]
        engine = create_engine(db_url, pool_pre_ping=True)
    else:
        engine = None

    SessionLocal = sessionmaker(bind=engine, expire_on_commit=False) if engine else None
    @asynccontextmanager
    async def lifespan(_app: FastAPI):
        if engine is not None:
            Base.metadata.create_all(bind=engine)
        yield

    app = FastAPI(title="Lala360 Memory API", version="1.0.0", lifespan=lifespan)

    def get_db() -> Generator[Session, None, None]:
        if SessionLocal is None:
            raise HTTPException(status_code=503, detail="Database is not configured")
        db = SessionLocal()
        try:
            yield db
        finally:
            db.close()

    def authorize(credentials: HTTPAuthorizationCredentials | None = Depends(security)):
        if not token:
            raise HTTPException(status_code=503, detail="Memory API token is not configured")
        supplied = credentials.credentials if credentials else ""
        if not hmac.compare_digest(supplied, token):
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid bearer token")
        return owner_id

    @app.get("/health")
    def health():
        return {"ok": True, "service": "lala360-memory-api", "database_configured": engine is not None}

    @app.get("/memories", response_model=list[MemoryRead])
    def list_memories(owner: str = Depends(authorize), db: Session = Depends(get_db)):
        return list(db.scalars(select(Memory).where(Memory.user_id == owner).order_by(Memory.created_at.desc())))

    @app.post("/memories", response_model=MemoryRead, status_code=201)
    def create_memory(payload: MemoryCreate, owner: str = Depends(authorize), db: Session = Depends(get_db)):
        now = datetime.now(timezone.utc)
        item = Memory(user_id=owner, content=payload.content.strip(), type=payload.type.strip(),
                      created_at=now, updated_at=now)
        db.add(item)
        db.commit()
        db.refresh(item)
        return item

    @app.put("/memories/{memory_id}", response_model=MemoryRead)
    def update_memory(memory_id: str, payload: MemoryUpdate,
                      owner: str = Depends(authorize), db: Session = Depends(get_db)):
        item = db.scalar(select(Memory).where(Memory.id == memory_id, Memory.user_id == owner))
        if item is None:
            raise HTTPException(status_code=404, detail="Memory not found")
        item.content = payload.content.strip()
        item.type = payload.type.strip()
        item.updated_at = datetime.now(timezone.utc)
        db.commit()
        db.refresh(item)
        return item

    @app.delete("/memories/{memory_id}", status_code=204)
    def delete_memory(memory_id: str, owner: str = Depends(authorize), db: Session = Depends(get_db)):
        item = db.scalar(select(Memory).where(Memory.id == memory_id, Memory.user_id == owner))
        if item is None:
            raise HTTPException(status_code=404, detail="Memory not found")
        db.delete(item)
        db.commit()
        return None

    return app


app = create_app()
