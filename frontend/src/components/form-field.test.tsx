import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Input } from '@/components/ui/input'
import { FormField } from './form-field'

describe('FormField', () => {
  it('links the label and the error to the control', () => {
    render(
      <FormField label="Project name" error="Enter a project name.">
        <Input />
      </FormField>,
    )

    const input = screen.getByLabelText('Project name')
    expect(input).toHaveAttribute('aria-invalid', 'true')
    expect(input).toHaveAccessibleDescription('Enter a project name.')
  })

  it('marks a valid control as valid', () => {
    render(
      <FormField label="Project name">
        <Input />
      </FormField>,
    )

    expect(screen.getByLabelText('Project name')).not.toHaveAttribute('aria-invalid')
  })
})
