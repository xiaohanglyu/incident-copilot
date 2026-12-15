import type { StatusTone } from '@/components/status-badge'

export type SampleIncident = {
  id: string
  title: string
  service: string
  status: { label: string; tone: StatusTone }
  owner: string
  openedAt: string
  region: string
  summary: string
}

const statuses: SampleIncident['status'][] = [
  { label: 'Investigating', tone: 'warning' },
  { label: 'Resolved', tone: 'success' },
  { label: 'Failed', tone: 'danger' },
  { label: 'Closed', tone: 'neutral' },
]

export const sampleIncidents: SampleIncident[] = Array.from({ length: 23 }, (_, index) => ({
  id: `INC-${String(1000 + index)}`,
  title: `Checkout latency above the service objective in batch ${index + 1}`,
  service: 'checkout-service-with-a-long-deployment-name',
  status: statuses[index % statuses.length]!,
  owner: 'Maximiliana Alexandrovna Konstantinopoulou-Smythe',
  openedAt: `2026-12-${String((index % 28) + 1).padStart(2, '0')} 08:${String(index).padStart(2, '0')} UTC`,
  region: 'europe-west4-availability-zone-b',
  summary: 'Database connection pool exhausted after a deployment raised the request rate',
}))

export const longErrorMessage =
  'The investigation service could not load the evidence for checkout-service-with-a-long-deployment-name because the upstream metrics backend returned an unexpected response: connection_reset_by_peer_while_reading_the_response_body_from_metrics-gateway.internal.example.com:9090/api/v1/query_range'
