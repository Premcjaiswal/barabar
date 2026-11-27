import * as RadixDialog from '@radix-ui/react-dialog'
import { X } from 'lucide-react'
import { useRef } from 'react'
import type { ReactNode } from 'react'

interface DialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  children: ReactNode
  /** Action buttons, shown in a row at the bottom. */
  footer?: ReactNode
}

/**
 * A modal dialog: centred on tablet and desktop, a bottom sheet on phones.
 * Focus is trapped inside, Escape and the close button dismiss it, and focus returns
 * to whatever opened it.
 */
export function Dialog({ open, onOpenChange, title, description, children, footer }: DialogProps) {
  // Our dialogs are opened from state, not from a Radix trigger, so Radix does not know
  // where focus came from. Remember it on open and hand it back on close.
  const returnFocusTo = useRef<HTMLElement | null>(null)
  const body = useRef<HTMLDivElement>(null)

  return (
    <RadixDialog.Root open={open} onOpenChange={onOpenChange}>
      <RadixDialog.Portal>
        <RadixDialog.Overlay className="fixed inset-0 z-40 animate-fade-in bg-charcoal/45" />
        <RadixDialog.Content
          // Without a description, tell Radix so explicitly rather than leave a dangling reference.
          {...(description ? {} : { 'aria-describedby': undefined })}
          onOpenAutoFocus={(event) => {
            returnFocusTo.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
            // Start in the first field when the dialog has one, so the user can type at once.
            // Otherwise Radix focuses the first control, which would be the close button.
            const firstField = body.current?.querySelector<HTMLElement>(
              'input:not([readonly]):not([disabled]):not([type="radio"]), textarea:not([disabled]), select:not([disabled])',
            )
            if (firstField) {
              event.preventDefault()
              firstField.focus()
            }
          }}
          onCloseAutoFocus={(event) => {
            event.preventDefault()
            returnFocusTo.current?.focus()
          }}
          className={
            'fixed z-50 flex max-h-[92dvh] w-full animate-dialog-in flex-col bg-surface shadow-dialog outline-none ' +
            'inset-x-0 bottom-0 rounded-t-dialog ' +
            'sm:inset-x-auto sm:bottom-auto sm:left-1/2 sm:top-1/2 sm:max-w-[560px] sm:-translate-x-1/2 sm:-translate-y-1/2 sm:rounded-dialog'
          }
        >
          <header className="flex items-start justify-between gap-4 border-b border-line px-5 py-4 sm:px-6">
            <div>
              <RadixDialog.Title className="font-display text-2xl leading-8 text-ink">{title}</RadixDialog.Title>
              {description && (
                <RadixDialog.Description className="mt-1 text-sm text-ink-soft">{description}</RadixDialog.Description>
              )}
            </div>
            <RadixDialog.Close
              aria-label="Close"
              className="-mr-2 inline-flex size-11 shrink-0 items-center justify-center rounded-full text-ink-soft transition-colors duration-150 hover:bg-sunken hover:text-ink"
            >
              <X aria-hidden="true" className="size-5" strokeWidth={1.5} />
            </RadixDialog.Close>
          </header>
          <div ref={body} className="overflow-y-auto px-5 py-5 sm:px-6">
            {children}
          </div>
          {footer && (
            <footer className="flex flex-col-reverse gap-2 border-t border-line px-5 py-4 sm:flex-row sm:justify-end sm:px-6">
              {footer}
            </footer>
          )}
        </RadixDialog.Content>
      </RadixDialog.Portal>
    </RadixDialog.Root>
  )
}
