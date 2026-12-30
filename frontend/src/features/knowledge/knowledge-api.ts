import type { Requester } from '@/api/api-client'
import { asObject, invalidResponse, nullableString, requiredString, type Decoder } from '@/api/decoders'
import { MAX_PAGE_SIZE } from '@/api/pagination'
import { fetchListPage, type ListResource } from '@/api/queries'
import { fetchAllPages } from '@/features/access/grants'
import type { UserReference } from '@/features/incidents/incident-api'
import { projectKeys, projectPath } from '@/features/projects/project-api'

export const DOCUMENT_TYPES = [
  'ARCHITECTURE',
  'RUNBOOK',
  'TROUBLESHOOTING',
  'API_DOCUMENTATION',
  'DEPLOYMENT',
  'POSTMORTEM',
  'GENERAL',
] as const

export type DocumentType = (typeof DOCUMENT_TYPES)[number]

export type KnowledgeBase = {
  id: string
  name: string
  description: string | null
  /** Whether AI Retrieval is on. */
  enabled: boolean
  documentCount: number
  revision: number
}

/** What the user fills in for a knowledge base. An empty description means none. */
export type KnowledgeBaseSettings = { name: string; description: string; enabled: boolean }

export type DocumentSummary = {
  id: string
  knowledgeBaseId: string
  title: string
  description: string | null
  type: DocumentType
  tags: string[]
  enabled: boolean
  updatedAt: string
}

/** A document's settings and the title it is shown under. Its draft has its own revision. */
export type KnowledgeDocument = DocumentSummary & { revision: number }

export type DocumentDraft = {
  documentId: string
  title: string
  description: string | null
  type: DocumentType
  tags: string[]
  body: string
  revision: number
  updatedBy: UserReference
  updatedAt: string
}

/** What the user writes. Tags are typed one per line. */
export type DocumentContent = { title: string; description: string; type: DocumentType; tags: string; body: string }

function requiredBoolean(object: Record<string, unknown>, key: string): boolean {
  const value = object[key]
  if (typeof value !== 'boolean') throw invalidResponse(key)
  return value
}

function wholeNumber(object: Record<string, unknown>, key: string, minimum: number): number {
  const value = object[key]
  if (typeof value !== 'number' || !Number.isInteger(value) || value < minimum) throw invalidResponse(key)
  return value
}

function documentType(object: Record<string, unknown>): DocumentType {
  const type = DOCUMENT_TYPES.find((known) => known === object.type)
  if (!type) throw invalidResponse('type')
  return type
}

function tags(object: Record<string, unknown>): string[] {
  if (!Array.isArray(object.tags) || object.tags.some((tag) => typeof tag !== 'string')) throw invalidResponse('tags')
  return object.tags as string[]
}

export const decodeKnowledgeBase: Decoder<KnowledgeBase> = (json) => {
  const object = asObject(json, 'knowledge base')
  return {
    id: requiredString(object, 'id'),
    name: requiredString(object, 'name'),
    description: nullableString(object, 'description'),
    enabled: requiredBoolean(object, 'enabled'),
    documentCount: wholeNumber(object, 'documentCount', 0),
    revision: wholeNumber(object, 'revision', 1),
  }
}

export const decodeDocumentSummary: Decoder<DocumentSummary> = (json) => {
  const object = asObject(json, 'document')
  return {
    id: requiredString(object, 'id'),
    knowledgeBaseId: requiredString(object, 'knowledgeBaseId'),
    title: requiredString(object, 'title'),
    description: nullableString(object, 'description'),
    type: documentType(object),
    tags: tags(object),
    enabled: requiredBoolean(object, 'enabled'),
    updatedAt: requiredString(object, 'updatedAt'),
  }
}

export const decodeDocument: Decoder<KnowledgeDocument> = (json) => ({
  ...decodeDocumentSummary(json),
  revision: wholeNumber(asObject(json, 'document'), 'revision', 1),
})

export const decodeDraft: Decoder<DocumentDraft> = (json) => {
  const object = asObject(json, 'draft')
  const updatedBy = asObject(object.updatedBy, 'updatedBy')
  // An empty body is a valid draft.
  if (typeof object.body !== 'string') throw invalidResponse('body')
  return {
    documentId: requiredString(object, 'documentId'),
    title: requiredString(object, 'title'),
    description: nullableString(object, 'description'),
    type: documentType(object),
    tags: tags(object),
    body: object.body,
    revision: wholeNumber(object, 'revision', 1),
    updatedBy: { id: requiredString(updatedBy, 'id'), displayName: nullableString(updatedBy, 'displayName') },
    updatedAt: requiredString(object, 'updatedAt'),
  }
}

/** Every key sits under its project's key, so leaving the project drops them all. */
export const knowledgeKeys = {
  all: (userId: string, projectId: string) => [...projectKeys.project(userId, projectId), 'knowledge'] as const,
  knowledgeBases: (userId: string, projectId: string) =>
    [...knowledgeKeys.all(userId, projectId), 'knowledge-bases'] as const,
  /** Every filter and page of the project's document list. */
  documentLists: (userId: string, projectId: string) => [...knowledgeKeys.all(userId, projectId), 'documents'] as const,
  document: (userId: string, projectId: string, documentId: string) =>
    [...knowledgeKeys.all(userId, projectId), 'document', documentId] as const,
  draft: (userId: string, projectId: string, documentId: string) =>
    [...knowledgeKeys.all(userId, projectId), 'draft', documentId] as const,
}

const knowledgeBasesPath = (projectId: string) => `${projectPath(projectId)}/knowledge-bases`
const knowledgeBasePath = (projectId: string, knowledgeBaseId: string) =>
  `${knowledgeBasesPath(projectId)}/${encodeURIComponent(knowledgeBaseId)}`
const documentsPath = (projectId: string) => `${projectPath(projectId)}/documents`
const documentPath = (projectId: string, documentId: string) =>
  `${documentsPath(projectId)}/${encodeURIComponent(documentId)}`

/** All of the project's bases, from every page: the page lists them, and forms choose among them. */
export function fetchKnowledgeBases(requester: Requester, projectId: string, signal?: AbortSignal) {
  const list = { path: knowledgeBasesPath(projectId), decodeItem: decodeKnowledgeBase }
  return fetchAllPages((page) => fetchListPage(requester, list, { page, size: MAX_PAGE_SIZE }, signal))
}

export function fetchKnowledgeBase(requester: Requester, projectId: string, knowledgeBaseId: string, signal?: AbortSignal) {
  return requester.request(knowledgeBasePath(projectId, knowledgeBaseId), { signal, decode: decodeKnowledgeBase })
}

function settingsBody(settings: KnowledgeBaseSettings) {
  return { name: settings.name.trim(), description: settings.description.trim() || null, enabled: settings.enabled }
}

export function createKnowledgeBase(requester: Requester, projectId: string, settings: KnowledgeBaseSettings) {
  return requester.request(knowledgeBasesPath(projectId), {
    method: 'POST',
    body: settingsBody(settings),
    decode: decodeKnowledgeBase,
  })
}

export function updateKnowledgeBase(
  requester: Requester,
  projectId: string,
  knowledgeBase: Pick<KnowledgeBase, 'id' | 'revision'>,
  settings: KnowledgeBaseSettings,
) {
  return requester.request(knowledgeBasePath(projectId, knowledgeBase.id), {
    method: 'PATCH',
    body: { ...settingsBody(settings), revision: knowledgeBase.revision },
    decode: decodeKnowledgeBase,
  })
}

export function deleteKnowledgeBase(requester: Requester, projectId: string, knowledgeBaseId: string) {
  return requester.request(knowledgeBasePath(projectId, knowledgeBaseId), { method: 'DELETE' })
}

/** Filter with `knowledgeBaseId`, or leave it out for every base. */
export function documentList(userId: string, projectId: string): ListResource<DocumentSummary> {
  return {
    key: knowledgeKeys.documentLists(userId, projectId),
    path: documentsPath(projectId),
    decodeItem: decodeDocumentSummary,
  }
}

export function fetchDocument(requester: Requester, projectId: string, documentId: string, signal?: AbortSignal) {
  return requester.request(documentPath(projectId, documentId), { signal, decode: decodeDocument })
}

/** Tags typed one per line, without blanks or repeats. */
export function splitTags(text: string): string[] {
  const names = text
    .split('\n')
    .map((tag) => tag.trim())
    .filter((tag) => tag !== '')
  return [...new Set(names)]
}

/** The request fields for the content. The body is sent exactly as written. */
export function contentBody(content: DocumentContent) {
  return {
    title: content.title.trim(),
    description: content.description.trim() || null,
    type: content.type,
    tags: splitTags(content.tags),
    body: content.body,
  }
}

export function createDocument(requester: Requester, projectId: string, knowledgeBaseId: string, content: DocumentContent) {
  return requester.request(documentsPath(projectId), {
    method: 'POST',
    body: { ...contentBody(content), knowledgeBaseId },
    decode: decodeDocument,
  })
}

export function updateDocument(
  requester: Requester,
  projectId: string,
  document: Pick<KnowledgeDocument, 'id' | 'revision'>,
  change: { knowledgeBaseId: string } | { enabled: boolean },
) {
  return requester.request(documentPath(projectId, document.id), {
    method: 'PATCH',
    body: { ...change, revision: document.revision },
    decode: decodeDocument,
  })
}

export function deleteDocument(requester: Requester, projectId: string, documentId: string) {
  return requester.request(documentPath(projectId, documentId), { method: 'DELETE' })
}

export function fetchDraft(requester: Requester, projectId: string, documentId: string, signal?: AbortSignal) {
  return requester.request(`${documentPath(projectId, documentId)}/draft`, { signal, decode: decodeDraft })
}

export function saveDraft(
  requester: Requester,
  projectId: string,
  documentId: string,
  content: DocumentContent,
  expectedRevision: number,
) {
  return requester.request(`${documentPath(projectId, documentId)}/draft`, {
    method: 'PUT',
    body: { ...contentBody(content), revision: expectedRevision },
    decode: decodeDraft,
  })
}
