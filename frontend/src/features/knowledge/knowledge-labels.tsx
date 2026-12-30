import { StatusBadge } from '@/components/status-badge'
import type { DocumentType } from './knowledge-api'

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

/** Shown only when AI Retrieval is off, which is the exception. */
export function AiRetrievalOffBadge() {
  return <StatusBadge tone="neutral">AI Retrieval off</StatusBadge>
}
