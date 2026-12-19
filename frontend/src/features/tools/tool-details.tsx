import { targetLabel, type Tool } from './tool-api'

/** A tool's inputs and the permissions it needs to run, opened from the list. */
export function ToolDetails({ tool }: { tool: Tool }) {
  return (
    <div className="grid gap-4 md:grid-cols-2">
      <section aria-label={`Inputs of ${tool.name}`} className="flex min-w-0 flex-col gap-2">
        <h3 className="text-sm font-semibold">Inputs</h3>
        {tool.inputs.length === 0 ? (
          <p className="text-sm text-muted-foreground">No inputs.</p>
        ) : (
          <ul className="flex flex-col gap-2">
            {tool.inputs.map((input) => (
              <li key={input.name} className="text-sm">
                <span className="font-mono font-medium">{input.name}</span>{' '}
                <span className="text-muted-foreground">
                  {input.types.join(' or ')}, {input.isRequired ? 'required' : 'optional'}
                </span>
                {input.description && <p className="text-muted-foreground [overflow-wrap:anywhere]">{input.description}</p>}
              </li>
            ))}
          </ul>
        )}
      </section>
      <section aria-label={`Permissions of ${tool.name}`} className="flex min-w-0 flex-col gap-2">
        <h3 className="text-sm font-semibold">Required to run</h3>
        <ul className="flex flex-col gap-1 text-sm">
          {tool.requiredPermissions.map((required) => (
            <li key={`${required.permission} ${required.target}`}>
              <span className="font-mono">{required.permission}</span>{' '}
              <span className="text-muted-foreground">{targetLabel(required.target)}</span>
            </li>
          ))}
        </ul>
      </section>
    </div>
  )
}
