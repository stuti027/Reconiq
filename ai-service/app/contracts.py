from typing import Any, Literal

from pydantic import BaseModel, Field


class InvestigationRequest(BaseModel):
    """Shared intake body for Phase 3 (one id) and Phase 6 (many ids)."""

    case_id: str
    source_phase: Literal["PHASE_3", "PHASE_6"]
    transaction_ids: list[str] = Field(min_length=1)
    context: dict[str, Any] = Field(default_factory=dict)
    # How often a reviewer has reopened the case. A higher number than before asks for a new investigation.
    reopen_count: int = Field(default=0, ge=0)


class InvestigateAck(BaseModel):
    case_id: str
    status: Literal["accepted", "already_received"]
