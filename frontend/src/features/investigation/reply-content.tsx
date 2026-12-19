import 'katex/dist/katex.min.css'
import { memo } from 'react'
import Markdown, { type Components } from 'react-markdown'
import rehypeKatex from 'rehype-katex'
import remarkGfm from 'remark-gfm'
import remarkMath from 'remark-math'

/*
 * Model output is untrusted. react-markdown never creates elements from raw HTML: it shows
 * the HTML as text. Its default URL check empties javascript: and other unsafe destinations.
 * Images are never loaded: only their description is shown.
 */
const components: Components = {
  h1: ({ node: _, ...props }) => <h1 className="mt-4 text-xl font-semibold first:mt-0" {...props} />,
  h2: ({ node: _, ...props }) => <h2 className="mt-4 text-lg font-semibold first:mt-0" {...props} />,
  h3: ({ node: _, ...props }) => <h3 className="mt-3 text-base font-semibold first:mt-0" {...props} />,
  h4: ({ node: _, ...props }) => <h4 className="mt-3 font-semibold first:mt-0" {...props} />,
  h5: ({ node: _, ...props }) => <h5 className="mt-3 font-medium first:mt-0" {...props} />,
  h6: ({ node: _, ...props }) => <h6 className="mt-3 font-medium text-muted-foreground first:mt-0" {...props} />,
  p: ({ node: _, ...props }) => <p className="my-2 first:mt-0 last:mb-0" {...props} />,
  ul: ({ node: _, ...props }) => <ul className="my-2 list-disc space-y-1 pl-5" {...props} />,
  ol: ({ node: _, ...props }) => <ol className="my-2 list-decimal space-y-1 pl-5" {...props} />,
  blockquote: ({ node: _, ...props }) => (
    <blockquote className="my-2 border-l-4 border-muted-foreground/30 pl-3 text-muted-foreground" {...props} />
  ),
  hr: ({ node: _, ...props }) => <hr className="my-3 border-border" {...props} />,
  a: ({ node: _, href, children }) =>
    href ? (
      <a href={href} target="_blank" rel="noopener noreferrer nofollow" className="text-primary underline">
        {children}
      </a>
    ) : (
      <span>{children}</span>
    ),
  img: ({ alt }) => <span className="text-muted-foreground">{alt ? `[Image: ${alt}]` : '[Image]'}</span>,
  table: ({ node: _, ...props }) => (
    <div className="my-2 max-w-full overflow-x-auto [overflow-wrap:normal]">
      <table className="border-collapse text-left" {...props} />
    </div>
  ),
  th: ({ node: _, ...props }) => <th className="border bg-muted/40 px-2 py-1 font-semibold" {...props} />,
  td: ({ node: _, ...props }) => <td className="border px-2 py-1 align-top" {...props} />,
  pre: ({ node: _, ...props }) => (
    <pre
      className="my-2 max-w-full overflow-x-auto rounded-md bg-muted/60 p-3 font-mono text-xs [overflow-wrap:normal] [&>code]:bg-transparent [&>code]:p-0"
      {...props}
    />
  ),
  code: ({ node: _, className, ...props }) => (
    <code className={`rounded bg-muted px-1 py-0.5 font-mono text-[0.9em] ${className ?? ''}`} {...props} />
  ),
}

const remarkPlugins = [remarkGfm, remarkMath]
const rehypePlugins = [rehypeKatex]

/**
 * An assistant reply rendered from Markdown, with tables and math. Used for saved replies
 * and for the text of a reply still streaming in; incomplete formatting shows as text.
 */
export const ReplyContent = memo(function ReplyContent({ text }: { text: string }) {
  return (
    <div className="min-w-0 [overflow-wrap:anywhere] [&_.katex-display]:max-w-full [&_.katex-display]:overflow-x-auto [&_.katex-display]:overflow-y-hidden [&_.katex-display]:py-1">
      <Markdown remarkPlugins={remarkPlugins} rehypePlugins={rehypePlugins} components={components}>
        {text}
      </Markdown>
    </div>
  )
})
