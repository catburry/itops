"""知识库接口：文档管理、重建索引、状态与检索调试。"""
import logging

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

from app import config
from app.kb_store import KBError, kb_store

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1/kb", tags=["knowledge-base"])


class KBDocumentRequest(BaseModel):
    title: str = Field(min_length=2, max_length=255, description="文档标题")
    content: str = Field(min_length=10, max_length=20000, description="文档正文")
    category: str | None = Field(default=None, description="NETWORK/HARDWARE/SOFTWARE/ACCOUNT/OTHER")
    source: str | None = Field(default=None, description="来源说明，缺省为手工录入")


class KBSearchRequest(BaseModel):
    query: str = Field(min_length=1, max_length=1000)
    top_k: int = Field(default=config.KB_TOP_K, ge=1, le=10)


def _public_doc(doc: dict) -> dict:
    return {
        "id": doc.get("id"),
        "title": doc.get("title"),
        "category": doc.get("category"),
        "source": doc.get("source"),
        "chunks": doc.get("chunks", 0),
        "createdAt": doc.get("created_at"),
        "excerpt": doc.get("excerpt", ""),
    }


@router.get("/status", summary="知识库状态")
async def status():
    return await kb_store.astatus()


@router.get("/documents", summary="文档列表")
async def list_documents():
    docs = await kb_store.alist_documents()
    return {"documents": [_public_doc(doc) for doc in docs], "count": len(docs)}


@router.post("/documents", summary="新增文档并建立向量索引")
async def create_document(req: KBDocumentRequest):
    try:
        doc = await kb_store.aadd_document(
            title=req.title,
            content=req.content,
            category=req.category,
            source=req.source,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except KBError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    return {"document": _public_doc(doc)}


@router.delete("/documents/{doc_id}", summary="删除文档及其向量")
async def delete_document(doc_id: str):
    removed = await kb_store.adelete_document(doc_id)
    if not removed:
        raise HTTPException(status_code=404, detail="文档不存在")
    return {"deleted": True, "id": doc_id}


@router.post("/reindex", summary="重建全部向量索引")
async def reindex():
    try:
        return await kb_store.areindex()
    except KBError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc


@router.post("/search", summary="检索调试：只返回命中片段")
async def search(req: KBSearchRequest):
    hits = await kb_store.aretrieve(req.query, req.top_k)
    return {"query": req.query, "hits": hits, "count": len(hits)}
