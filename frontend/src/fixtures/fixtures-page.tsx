import { useRef, useState, type FormEvent } from 'react'
import { toast } from 'sonner'
import { FormField } from '@/components/form-field'
import { PaginationControls } from '@/components/pagination-controls'
import { EmptyState, ErrorState, LoadingState } from '@/components/states'
import { StatusBadge } from '@/components/status-badge'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Input } from '@/components/ui/input'
import { NativeSelect } from '@/components/ui/native-select'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { longErrorMessage, sampleIncidents } from './sample-incidents'

const PAGE_SIZE = 10

/** Development only: every shared component in the states that have no real screen yet. */
export function FixturesPage() {
  return (
    <div className="flex flex-col gap-10">
      <Section title="Status badges">
        <div className="flex flex-wrap gap-2">
          <StatusBadge tone="success">Active</StatusBadge>
          <StatusBadge tone="warning">Investigating</StatusBadge>
          <StatusBadge tone="danger">Failed</StatusBadge>
          <StatusBadge tone="neutral">Disabled</StatusBadge>
          <StatusBadge tone="info">Shared</StatusBadge>
        </div>
      </Section>
      <Section title="Wide table">
        <IncidentTable />
      </Section>
      <Section title="States">
        <LoadingState label="Loading incidents…" />
        <EmptyState title="No incidents yet">Incidents your team opens appear here.</EmptyState>
        <ErrorState error={{ message: longErrorMessage, requestId: 'f3b1c2d4-5e6f-4a7b-8c9d-0e1f2a3b4c5d' }} onRetry={() => {}} />
      </Section>
      <Section title="Form and dialog">
        <ProjectForm />
      </Section>
    </div>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="flex min-w-0 flex-col gap-3">
      <h2 className="text-lg font-semibold">{title}</h2>
      {children}
    </section>
  )
}

function IncidentTable() {
  const [page, setPage] = useState(0)
  const totalPages = Math.ceil(sampleIncidents.length / PAGE_SIZE)
  const rows = sampleIncidents.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE)
  return (
    <div className="flex min-w-0 flex-col gap-3">
      <Table aria-label="Incidents">
        <TableHeader>
          <TableRow>
            <TableHead>ID</TableHead>
            <TableHead>Title</TableHead>
            <TableHead>Service</TableHead>
            <TableHead>Status</TableHead>
            <TableHead>Owner</TableHead>
            <TableHead>Opened</TableHead>
            <TableHead>Region</TableHead>
            <TableHead>Summary</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {rows.map((incident) => (
            <TableRow key={incident.id}>
              <TableCell className="font-mono">{incident.id}</TableCell>
              <TableCell>{incident.title}</TableCell>
              <TableCell>{incident.service}</TableCell>
              <TableCell>
                <StatusBadge tone={incident.status.tone}>{incident.status.label}</StatusBadge>
              </TableCell>
              <TableCell>{incident.owner}</TableCell>
              <TableCell>{incident.openedAt}</TableCell>
              <TableCell>{incident.region}</TableCell>
              <TableCell>{incident.summary}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <PaginationControls page={page} totalPages={totalPages} onPageChange={setPage} />
    </div>
  )
}

type ProjectErrors = { name?: string; environment?: string }

function validate(name: string, environment: string): ProjectErrors {
  const errors: ProjectErrors = {}
  if (name.trim() === '') errors.name = 'Enter a project name.'
  else if (name.trim().length > 100) errors.name = 'Use 100 characters or fewer.'
  if (environment === '') errors.environment = 'Choose an environment.'
  return errors
}

function ProjectForm() {
  const [name, setName] = useState('')
  const [environment, setEnvironment] = useState('')
  const [errors, setErrors] = useState<ProjectErrors>({})
  const [isConfirming, setConfirming] = useState(false)
  const submitButton = useRef<HTMLButtonElement>(null)

  function submit(event: FormEvent) {
    event.preventDefault()
    const found = validate(name, environment)
    setErrors(found)
    if (Object.keys(found).length === 0) setConfirming(true)
  }

  function create() {
    setConfirming(false)
    toast.success(`Created ${name.trim()}`)
  }

  return (
    <form noValidate onSubmit={submit} className="flex max-w-md flex-col gap-4 rounded-lg border bg-white p-4">
      <FormField label="Project name" error={errors.name}>
        <Input value={name} onChange={(event) => setName(event.target.value)} autoComplete="off" />
      </FormField>
      <FormField label="Environment" error={errors.environment}>
        <NativeSelect value={environment} onChange={(event) => setEnvironment(event.target.value)}>
          <option value="">Choose…</option>
          <option value="production">Production</option>
          <option value="staging">Staging</option>
        </NativeSelect>
      </FormField>
      <Button ref={submitButton} type="submit" className="self-start">
        Create project
      </Button>

      <Dialog open={isConfirming} onOpenChange={setConfirming}>
        <DialogContent returnFocusTo={submitButton}>
          <DialogHeader>
            <DialogTitle>Create this project?</DialogTitle>
            <DialogDescription>
              {name.trim()} in {environment}. Members you add later can see its incidents, investigations and
              reports. You can rename the project or change its description at any time.
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="outline">Cancel</Button>
            </DialogClose>
            <Button onClick={create}>Create</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </form>
  )
}
