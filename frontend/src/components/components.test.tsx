import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { Button } from './Button'
import { Dialog } from './Dialog'
import { TextField } from './Field'
import { MoneyField } from './MoneyField'
import { Amount, ErrorState } from './primitives'

describe('Button', () => {
  it('is a plain button by default so it never submits a form by accident', () => {
    render(<Button>Save</Button>)
    expect(screen.getByRole('button', { name: 'Save' }).getAttribute('type')).toBe('button')
  })

  it('calls onClick', async () => {
    const onClick = vi.fn()
    render(<Button onClick={onClick}>Save</Button>)
    await userEvent.click(screen.getByRole('button', { name: 'Save' }))
    expect(onClick).toHaveBeenCalledTimes(1)
  })

  it('while loading it is busy, disabled and ignores clicks', async () => {
    const onClick = vi.fn()
    render(
      <Button loading onClick={onClick}>
        Save
      </Button>,
    )
    const button = screen.getByRole('button', { name: 'Save' }) as HTMLButtonElement
    expect(button.getAttribute('aria-busy')).toBe('true')
    expect(button.disabled).toBe(true)
    await userEvent.click(button)
    expect(onClick).not.toHaveBeenCalled()
  })
})

describe('TextField', () => {
  it('ties the label, hint and error to the input', () => {
    const { rerender } = render(<TextField label="Email" hint="We never share it." />)
    const input = screen.getByLabelText('Email')
    const hintId = input.getAttribute('aria-describedby')
    expect(hintId).toBeTruthy()
    expect(document.getElementById(hintId!)?.textContent).toBe('We never share it.')
    expect(input.getAttribute('aria-invalid')).toBeNull()

    rerender(<TextField label="Email" hint="We never share it." error="Enter a full email address." />)
    const invalid = screen.getByLabelText('Email')
    expect(invalid.getAttribute('aria-invalid')).toBe('true')
    const described = invalid.getAttribute('aria-describedby')!.split(' ')
    expect(document.getElementById(described[0])?.textContent).toBe('Enter a full email address.')
  })
})

function MoneyHarness({ onChange }: { onChange: (v: number | null) => void }) {
  const [value, setValue] = useState<number | null>(null)
  return (
    <>
      <MoneyField
        label="Amount"
        valueMinor={value}
        onChange={(v) => {
          setValue(v)
          onChange(v)
        }}
      />
      <button type="button" onClick={() => setValue(50000)}>
        Set 500
      </button>
    </>
  )
}

describe('MoneyField', () => {
  it('reports paise as the user types and formats on blur', async () => {
    const onChange = vi.fn()
    render(<MoneyHarness onChange={onChange} />)
    const input = screen.getByLabelText('Amount') as HTMLInputElement

    await userEvent.type(input, '1200.5')
    expect(onChange).toHaveBeenLastCalledWith(120050)

    await userEvent.tab()
    expect(input.value).toBe('1,200.50')
  })

  it('refuses letters and a third decimal place', async () => {
    const onChange = vi.fn()
    render(<MoneyHarness onChange={onChange} />)
    const input = screen.getByLabelText('Amount') as HTMLInputElement

    await userEvent.type(input, '12abc.345')
    expect(input.value).toBe('12.34')
    expect(onChange).toHaveBeenLastCalledWith(1234)
  })

  it('reports null when cleared', async () => {
    const onChange = vi.fn()
    render(<MoneyHarness onChange={onChange} />)
    const input = screen.getByLabelText('Amount')

    await userEvent.type(input, '5')
    await userEvent.clear(input)
    expect(onChange).toHaveBeenLastCalledWith(null)
  })

  it('shows a value set from outside', async () => {
    render(<MoneyHarness onChange={() => {}} />)
    await userEvent.click(screen.getByRole('button', { name: 'Set 500' }))
    expect((screen.getByLabelText('Amount') as HTMLInputElement).value).toBe('500.00')
  })
})

function DialogHarness() {
  const [open, setOpen] = useState(false)
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>
        Open
      </button>
      <button type="button">Outside</button>
      <Dialog open={open} onOpenChange={setOpen} title="Add expense" description="Split a cost with your circle.">
        <TextField label="Description" />
        <button type="button">Last</button>
      </Dialog>
    </>
  )
}

describe('Dialog', () => {
  it('is hidden until opened, then has an accessible name and description', async () => {
    render(<DialogHarness />)
    expect(screen.queryByRole('dialog')).toBeNull()

    await userEvent.click(screen.getByRole('button', { name: 'Open' }))
    const dialog = screen.getByRole('dialog', { name: 'Add expense' })
    expect(within(dialog).getByText('Split a cost with your circle.')).toBeTruthy()
  })

  it('starts in the first field, so the user can type straight away', async () => {
    render(<DialogHarness />)
    await userEvent.click(screen.getByRole('button', { name: 'Open' }))
    expect(document.activeElement).toBe(screen.getByLabelText('Description'))

    await userEvent.keyboard('Dinner')
    expect((screen.getByLabelText('Description') as HTMLInputElement).value).toBe('Dinner')
  })

  it('moves focus inside and keeps Tab from leaving', async () => {
    render(<DialogHarness />)
    await userEvent.click(screen.getByRole('button', { name: 'Open' }))
    const dialog = screen.getByRole('dialog')
    expect(dialog.contains(document.activeElement)).toBe(true)

    for (let i = 0; i < 8; i++) {
      await userEvent.tab()
      expect(dialog.contains(document.activeElement)).toBe(true)
    }
  })

  it('closes on Escape and returns focus to the button that opened it', async () => {
    render(<DialogHarness />)
    const opener = screen.getByRole('button', { name: 'Open' })
    await userEvent.click(opener)

    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).toBeNull()
    // Focus is handed back just after the dialog unmounts.
    await waitFor(() => expect(document.activeElement).toBe(opener))
  })

  it('closes from the close button', async () => {
    render(<DialogHarness />)
    await userEvent.click(screen.getByRole('button', { name: 'Open' }))
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(screen.queryByRole('dialog')).toBeNull()
  })
})

describe('Amount', () => {
  it('signs balances so meaning does not depend on colour', () => {
    const { container, rerender } = render(<Amount minor={1408500} kind="balance" />)
    expect(container.textContent).toBe('+₹14,085.00')
    rerender(<Amount minor={-161250} kind="balance" />)
    expect(container.textContent).toBe('−₹1,612.50')
    rerender(<Amount minor={0} kind="balance" />)
    expect(container.textContent).toBe('₹0.00')
  })

  it('shows plain amounts without a sign', () => {
    const { container } = render(<Amount minor={480000} />)
    expect(container.textContent).toBe('₹4,800.00')
  })
})

describe('ErrorState', () => {
  it('announces itself and offers a retry', async () => {
    const onRetry = vi.fn()
    render(
      <ErrorState title="We couldn't load this." onRetry={onRetry}>
        Check your connection.
      </ErrorState>,
    )
    expect(screen.getByRole('alert').textContent).toContain("We couldn't load this.")
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(onRetry).toHaveBeenCalledTimes(1)
  })
})
