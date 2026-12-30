import { StatusBadge } from '@/components/status-badge'
import type { DocumentSummary, DocumentType } from './knowledge-api'

const DOCUMENT_TYPE_LABELS: Record<DocumentType, string> = {
  ARCHITECTURE: 'Architecture',
  RUNBOOK: 'Runbook',
  TROUBLESHOOTING: 'Troubleshooting',
  API_DOCUMENTATION: 'API Documentation',
  DEPLOYMENT: 'Deployment',
  POSTMORTEM: 'Postmortem',
  GENERAL: 'General',
}

export function documentTypeLabel(type: DocumentType) {
  return DOCUMENT_TYPE_LABELS[type]
}

export function documentCountLabel(count: number) {
  return count === 1 ? '1 document' : `${count} documents`
}

/** Draft before the first publication, then the current version, with a note when a draft is waiting. */
export function DocumentStatusBadges({ document }: { document: Pick<DocumentSummary, 'status' | 'versionNumber' | 'hasDraft'> }) {
  if (document.status === 'DRAFT') return <StatusBadge tone="neutral">Draft</StatusBadge>
  return (
    <>
      <StatusBadge tone="success">Published v{document.versionNumber}</StatusBadge>
      {document.hasDraft && <StatusBadge tone="warning">Unpublished changes</StatusBadge>}
    </>
  )
}

/** Shown only when AI Retrieval is off, which is the exception. */
export function AiRetrievalOffBadge() {
  return <StatusBadge tone="neutral">AI Retrieval off</StatusBadge>
}
