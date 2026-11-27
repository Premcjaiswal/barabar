import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { PublicFooter, PublicHeader } from '../landing/PublicChrome'

export interface LegalSection {
  /** Used in the address as #id, so it must stay stable once published. */
  id: string
  title: string
  body: ReactNode
}

/** The date the text of the legal pages last changed. Update it whenever either page is edited. */
export const LEGAL_UPDATED = '26 November 2026'

/**
 * Where to write to about privacy or these terms. Set VITE_CONTACT_EMAIL when building for
 * a public deployment. Without it the pages say plainly that this copy has no contact
 * address, rather than showing one that nobody reads.
 */
const CONTACT_EMAIL: string | undefined = import.meta.env.VITE_CONTACT_EMAIL || undefined

export function ContactLine() {
  return CONTACT_EMAIL ? (
    <>
      Write to us at{' '}
      <a href={`mailto:${CONTACT_EMAIL}`} className="rounded-sm font-semibold text-accent-ink underline underline-offset-4">
        {CONTACT_EMAIL}
      </a>
      .
    </>
  ) : (
    <>
      This copy of Barabar is running for development and testing, and has no contact address. A public deployment
      shows its contact address here.
    </>
  )
}

interface LegalPageProps {
  title: string
  /** One or two sentences that sum the page up in plain words. */
  summary: ReactNode
  sections: LegalSection[]
  /** The other legal page, linked at the foot. */
  other: { to: string; label: string }
}

/** A readable text page with a table of contents: the frame for Privacy and Terms. */
export function LegalPage({ title, summary, sections, other }: LegalPageProps) {
  return (
    <div className="flex min-h-dvh flex-col bg-paper text-ink">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-control focus:bg-surface focus:px-4 focus:py-2 focus:font-semibold"
      >
        Skip to content
      </a>
      <PublicHeader />
      <main id="main" className="mx-auto w-full max-w-[1080px] flex-1 px-4 pb-20 pt-8 sm:px-6 sm:pt-12">
        <header className="max-w-[68ch]">
          <h1 className="text-[32px] leading-[38px] sm:text-5xl sm:leading-[54px]">{title}</h1>
          <p className="mt-2 text-sm text-ink-soft">Last updated {LEGAL_UPDATED}</p>
          <p className="mt-5 text-lg leading-7 text-ink">{summary}</p>
        </header>

        <div className="mt-10 grid gap-10 lg:grid-cols-[240px_minmax(0,1fr)] lg:gap-14">
          <nav aria-labelledby="legal-contents" className="lg:sticky lg:top-8 lg:self-start">
            <h2 id="legal-contents" className="font-sans text-xs font-semibold uppercase tracking-[0.06em] text-ink-soft">
              On this page
            </h2>
            <ol className="mt-3 flex flex-col border-l border-line">
              {sections.map((section, index) => (
                <li key={section.id}>
                  <a
                    href={`#${section.id}`}
                    className="-ml-px flex min-h-9 items-center border-l border-transparent py-1 pl-4 text-sm text-ink-soft transition-colors duration-150 hover:border-accent hover:text-ink"
                  >
                    {index + 1}. {section.title}
                  </a>
                </li>
              ))}
            </ol>
          </nav>

          <div className="flex max-w-[68ch] flex-col gap-10">
            {sections.map((section, index) => (
              <section key={section.id} id={section.id} aria-labelledby={`${section.id}-title`} className="scroll-mt-8">
                <h2 id={`${section.id}-title`} className="text-2xl leading-[30px]">
                  {index + 1}. {section.title}
                </h2>
                <div className="mt-3 flex flex-col gap-3 text-ink">{section.body}</div>
              </section>
            ))}
            <p className="border-t border-line pt-6 text-ink-soft">
              See also:{' '}
              <Link to={other.to} className="rounded-sm font-semibold text-accent-ink underline underline-offset-4">
                {other.label}
              </Link>
            </p>
          </div>
        </div>
      </main>
      <PublicFooter />
    </div>
  )
}

/** A bulleted list in the legal text. */
export function Points({ children }: { children: ReactNode }) {
  return <ul className="flex list-disc flex-col gap-1.5 pl-5">{children}</ul>
}
