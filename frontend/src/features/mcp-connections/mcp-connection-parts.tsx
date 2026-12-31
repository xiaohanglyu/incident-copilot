import { StatusBadge } from '@/components/status-badge'
import type { McpTestResult } from './mcp-connection-api'

export function ConnectionStatusBadge({ enabled }: { enabled: boolean }) {
  return enabled ? <StatusBadge tone="success">Enabled</StatusBadge> : <StatusBadge tone="neutral">Disabled</StatusBadge>
}

export function TestResultBadge({ result }: { result: McpTestResult }) {
  if (result === 'SUCCESS') return <StatusBadge tone="success">Test passed</StatusBadge>

  if (result === 'FAILED') return <StatusBadge tone="danger">Test failed</StatusBadge>
  return <StatusBadge tone="neutral">Untested</StatusBadge>
}
