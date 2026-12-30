import { MarkdownContent } from '@/components/markdown-content'
import type { DocumentVersion } from './knowledge-api'
import { documentTypeLabel } from './knowledge-labels'

/** Published content as readers see it. The caption says who published it and when. */
export function DocumentContentView({
  content,
  caption,
}: {
  content: Pick<DocumentVersion, 'type' | 'description' | 'tags' | 'body'>
  caption: string
}) {
  return (
    <article aria-label="Document content" className="flex min-w-0 flex-col gap-3 rounded-lg border bg-white p-4">
      <p className="text-sm text-muted-foreground [overflow-wrap:anywhere]">
        {documentTypeLabel(content.type)} · {caption}
      </p>
      {content.description && <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">{content.description}</p>}
      {content.tags.length > 0 && (
        <ul aria-label="Tags" className="flex flex-wrap gap-2 text-sm">
          {content.tags.map((tag) => (
            <li key={tag} className="rounded-md bg-muted px-2 py-0.5 [overflow-wrap:anywhere]">
              {tag}
            </li>
          ))}
        </ul>
      )}
      {content.body.trim() === '' ? (
        <p className="text-muted-foreground">This document has no text.</p>
      ) : (
        <MarkdownContent text={content.body} />
      )}
    </article>
  )
}
