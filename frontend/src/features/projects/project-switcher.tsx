import { useId } from 'react'
import { useMatch, useNavigate } from 'react-router'
import { Label } from '@/components/ui/label'
import { NativeSelect } from '@/components/ui/native-select'
import { useActiveProjects } from './use-projects'

/** Chooses the current project. The choice lives in the URL, so it survives a refresh. */
export function ProjectSwitcher({ onSwitch }: { onSwitch?: () => void }) {
  const projects = useActiveProjects()
  const selectId = useId()
  const navigate = useNavigate()
  const currentId = useMatch('/projects/:projectId/*')?.params.projectId ?? ''

  if (projects.status !== 'success' || projects.data.length === 0) return null
  const isListed = projects.data.some((project) => project.id === currentId)

  return (
    <div className="flex flex-col gap-1.5 px-3 pb-4">
      <Label htmlFor={selectId} className="text-xs text-slate-400">
        Current project
      </Label>
      <NativeSelect
        id={selectId}
        className="border-white/20 bg-slate-900 text-slate-100"
        value={isListed ? currentId : ''}
        onChange={(event) => {
          if (!event.target.value) return
          navigate(`/projects/${event.target.value}`)
          onSwitch?.()
        }}
      >
        <option value="">{currentId && !isListed ? 'Other project' : 'Choose a project…'}</option>
        {projects.data.map((project) => (
          <option key={project.id} value={project.id}>
            {project.name}
          </option>
        ))}
      </NativeSelect>
    </div>
  )
}
