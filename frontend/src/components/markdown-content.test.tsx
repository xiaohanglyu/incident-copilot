import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { MarkdownContent } from './markdown-content'

function renderMarkdown(text: string) {
  return render(<MarkdownContent text={text} />).container
}

describe('MarkdownContent', () => {
  it('shows a heading without the leading hashes', () => {
    renderMarkdown('### 核心问题诊断\n\n连接池耗尽。')

    expect(screen.getByRole('heading', { level: 3, name: '核心问题诊断' })).toBeInTheDocument()
    expect(screen.queryByText(/###/)).not.toBeInTheDocument()
  })

  it('keeps nested list hierarchy and inline emphasis', () => {
    const container = renderMarkdown('- Database\n  - **pool** is *full*\n  - ~~cache~~ ruled out\n- Network')

    const outer = container.querySelector('ul')!
    const inner = outer.querySelector<HTMLUListElement>('li ul')!
    expect(within(inner).getAllByRole('listitem')).toHaveLength(2)
    expect(within(inner).getByText('pool').tagName).toBe('STRONG')
    expect(within(inner).getByText('full').tagName).toBe('EM')
    expect(within(inner).getByText('cache').tagName).toBe('DEL')
  })

  it('shows a quote, a horizontal rule, and an HTTPS link as separate elements', () => {
    const container = renderMarkdown('> Seen before.\n\n---\n\nSee [runbook](https://example.com/runbook).')

    expect(container.querySelector('blockquote')).toHaveTextContent('Seen before.')
    expect(container.querySelector('hr')).toBeInTheDocument()
    const link = screen.getByRole('link', { name: 'runbook' })
    expect(link).toHaveAttribute('href', 'https://example.com/runbook')
    expect(link).toHaveAttribute('rel', expect.stringContaining('noopener'))
  })

  it('shows table headers above their data cells', () => {
    renderMarkdown('| Service | Errors |\n|---|---|\n| checkout | 184 |')

    const table = screen.getByRole('table')
    const headers = within(table).getAllByRole('columnheader').map((cell) => cell.textContent)
    expect(headers).toEqual(['Service', 'Errors'])
    const rows = within(table).getAllByRole('row')
    expect(within(rows[1]!).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['checkout', '184'])
    expect(table.parentElement).toHaveClass('overflow-x-auto')
  })

  it('shows inline code in a monospace element within the sentence', () => {
    renderMarkdown('执行 `SELECT * FROM orders` to check the queue.')

    const code = screen.getByText('SELECT * FROM orders')
    expect(code.tagName).toBe('CODE')
    expect(code).toHaveClass('font-mono', 'bg-muted')
    expect(code.closest('p')).toHaveTextContent('执行 SELECT * FROM orders to check the queue.')
  })

  it('keeps whitespace and formatting characters in fenced code', () => {
    const sql = 'SELECT *\n  FROM orders\n WHERE note = \'**urgent**\';'
    const java = 'class Pool {\n    int _size_ = 10; // # not a heading\n}'
    const container = renderMarkdown(`\`\`\`sql\n${sql}\n\`\`\`\n\n\`\`\`java\n${java}\n\`\`\``)

    const blocks = container.querySelectorAll('pre > code')
    expect(blocks).toHaveLength(2)
    expect(blocks[0]!.textContent).toBe(`${sql}\n`)
    expect(blocks[1]!.textContent).toBe(`${java}\n`)
    expect(container.querySelector('pre strong, pre em, pre h1')).toBeNull()
    expect(container.querySelector('pre')).toHaveClass('overflow-x-auto')
  })

  it('renders inline math within the sentence', () => {
    const container = renderMarkdown('Lost orders: $184 \\times 7.5 \\approx 1{,}380$ in total.')

    const paragraph = container.querySelector('p')!
    const math = paragraph.querySelector('.katex')!
    expect(math).toBeInTheDocument()
    expect(paragraph.querySelector('.katex-display')).toBeNull()
    expect(math.querySelector('.katex-html')).toHaveTextContent('×')
    expect(math.querySelector('.katex-html')).toHaveTextContent('≈')
    expect(paragraph).toHaveTextContent(/^Lost orders:.*in total\.$/)
  })

  it('renders display math on its own line', () => {
    const container = renderMarkdown('Total:\n\n$$\nE = mc^2\n$$\n\nDone.')

    const display = container.querySelector('.katex-display')
    expect(display).toBeInTheDocument()
    expect(display!.closest('p')).toBeNull()
  })

  it('shows an invalid formula as its source while the rest renders', () => {
    const container = renderMarkdown('## Result\n\nBad: $\\frac{1}{$ here.\n\nGood: $x^2$')

    expect(screen.getByRole('heading', { level: 2, name: 'Result' })).toBeInTheDocument()
    expect(container.querySelector('.katex-error')).toHaveTextContent('\\frac{1}{')
    expect(container.querySelectorAll('.katex')).not.toHaveLength(0)
  })

  it('keeps plain text readable', () => {
    renderMarkdown('The pool is exhausted.\nRestart the service.')

    expect(screen.getByText(/The pool is exhausted\.\s+Restart the service\./)).toBeInTheDocument()
  })

  it('stays readable before closing delimiters arrive', () => {
    const container = renderMarkdown('## Cause\n\nThe **pool is $x \\times\n\n```sql\nSELECT 1')

    expect(screen.getByRole('heading', { name: 'Cause' })).toBeInTheDocument()
    expect(container).toHaveTextContent('The **pool is $x \\times')
    expect(container.querySelector('pre > code')).toHaveTextContent('SELECT 1')
  })

  it('shows a script tag as text and creates no script element', () => {
    const container = renderMarkdown('<script>window.hacked = true</script>\n\nHi <img src=x onerror=alert(1)>')

    expect(container.querySelector('script')).toBeNull()
    expect(container.querySelector('img')).toBeNull()
    expect(container).toHaveTextContent('<script>window.hacked = true</script>')
    expect(container).toHaveTextContent('<img src=x onerror=alert(1)>')
  })

  it('does not link to a javascript: destination', () => {
    const container = renderMarkdown('[click](javascript:alert(1)) and [also](JaVaScRiPt:alert(2))')

    expect(screen.queryByRole('link')).not.toBeInTheDocument()
    expect(container.innerHTML).not.toMatch(/javascript:/i)
    expect(container).toHaveTextContent('click and also')
  })

  it('shows an image reference as text without loading it', () => {
    const container = renderMarkdown('![error graph](https://images.example.com/graph.png)')

    expect(container.querySelector('img')).toBeNull()
    expect(container.innerHTML).not.toContain('images.example.com')
    expect(container).toHaveTextContent('[Image: error graph]')
  })

  it('lets wide display equations scroll inside the content', () => {
    const container = renderMarkdown('$$\nx = 1\n$$')

    expect(container.firstElementChild).toHaveClass('[&_.katex-display]:overflow-x-auto', 'min-w-0')
  })
})
