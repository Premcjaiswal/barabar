import { ContactLine, LegalPage, Points } from './LegalLayout'
import type { LegalSection } from './LegalLayout'

/*
 * Every statement here describes what the application actually does. If the behaviour
 * changes (what is stored, the cookie, retention, what deleting an account erases), change
 * this text in the same piece of work and update LEGAL_UPDATED.
 */
const sections: LegalSection[] = [
  {
    id: 'who',
    title: 'Who runs Barabar',
    body: (
      <>
        <p>
          Barabar is a student project, built and run by a small college team. It is not a company and it is not a
          payment service. In this policy, "we" means that team.
        </p>
        <p>
          <ContactLine />
        </p>
      </>
    ),
  },
  {
    id: 'what',
    title: 'What we store',
    body: (
      <>
        <p>
          <strong>Your account.</strong> Your name, your email address and, if you choose to add it, your phone number.
          Your password is stored only as a one-way hash, which cannot be turned back into the password. If you sign in
          with Google, we store the identifier Google gives us for your account and whether Google has confirmed your
          email address; we never see your Google password.
        </p>
        <p>
          <strong>What you put in your circles.</strong> The circles you start or join, the names of the people in
          them, and the expenses, payments, notes and repeating expenses that you and the other members record. A
          history of changes in each circle is kept so that mistakes can be seen and undone.
        </p>
        <p>
          <strong>What keeps you signed in.</strong> A record of each time you sign in, held as a hash, so that you
          stay signed in and can be signed out.
        </p>
        <p>
          <strong>Technical records.</strong> The server keeps a log of requests for finding faults, which includes
          the address your request came from. That address is also used, in memory only, to limit repeated attempts to
          log in or register.
        </p>
        <p>We do not store card numbers, bank details or UPI IDs. Barabar never moves money.</p>
      </>
    ),
  },
  {
    id: 'use',
    title: 'What we use it for',
    body: (
      <>
        <p>Only to run Barabar for you and the people in your circles:</p>
        <Points>
          <li>to sign you in and keep your account safe;</li>
          <li>to show your circles, work out balances and keep the history of each circle;</li>
          <li>
            to send you two kinds of email: one to confirm your address when you register, and one when you ask to
            reset your password.
          </li>
        </Points>
        <p>
          We do not show adverts, we do not sell or rent your information, and we do not use analytics or tracking
          tools. We do not send marketing email.
        </p>
      </>
    ),
  },
  {
    id: 'others',
    title: 'What other people can see',
    body: (
      <>
        <p>
          The members of a circle can see that circle: its name, the names of the people in it, and every expense,
          payment and note recorded in it, including who added each one.
        </p>
        <p>
          They see the name you use in that circle. They never see your email address or your phone number. People
          outside your circles see nothing of them.
        </p>
        <p>
          An invite link shows whoever opens it the circle's name, the name it was made for, the name of the person
          who made it and how many people are in the circle. It shows nothing else until they sign in and join. Links
          expire, and anyone in the circle can cancel one.
        </p>
      </>
    ),
  },
  {
    id: 'shared',
    title: 'Who else handles it',
    body: (
      <>
        <p>Your information stays on the server that runs Barabar, apart from two cases:</p>
        <Points>
          <li>an email provider delivers the two kinds of email described above, and so handles your email address;</li>
          <li>Google, if you choose "Continue with Google", confirms to us who you are.</li>
        </Points>
        <p>We would also hand information over if a law required us to.</p>
      </>
    ),
  },
  {
    id: 'cookies',
    title: 'Cookies and your browser',
    body: (
      <>
        <p>
          Barabar sets one cookie, named <code className="rounded bg-sunken px-1 py-0.5 text-sm">barabar_refresh</code>. It keeps you signed in for up to 30 days, cannot
          be read by scripts, and is sent only to our own sign-in addresses. It is necessary for signing in, so there
          is no cookie banner to accept or decline.
        </p>
        <p>
          There are no advertising or tracking cookies, and nothing is kept in your browser's storage. Fonts are
          served from our own site. The only request your browser makes to anyone else is to Google, and only on the
          log-in and register pages when Google sign-in is switched on.
        </p>
      </>
    ),
  },
  {
    id: 'keeping',
    title: 'How long we keep it',
    body: (
      <>
        <Points>
          <li>Your account and your circles are kept until you delete them.</li>
          <li>A deleted expense or payment stays in its circle, hidden, so that it can be restored.</li>
          <li>A deleted circle is hidden from everyone at once and erased for good 30 days later.</li>
          <li>Links for confirming an email address or resetting a password stop working within a day.</li>
          <li>Backups of the database may hold erased information for up to 30 days before they are replaced.</li>
        </Points>
      </>
    ),
  },
  {
    id: 'deleting',
    title: 'Deleting your account',
    body: (
      <>
        <p>
          You can delete your account yourself, at any time, from the Account page. Before you confirm, you are shown
          exactly what will be affected.
        </p>
        <p>
          Deleting erases your name, email address, phone number, password and Google link, and signs you out
          everywhere. It cannot be undone.
        </p>
        <p>
          The expenses and payments you were part of are not erased, because they are also the records of the other
          people in your circles and their balances depend on them. They stay under the name "Deleted user", with
          nothing that identifies you. If you were the only person in a circle who could sign in, that circle is
          deleted too.
        </p>
      </>
    ),
  },
  {
    id: 'choices',
    title: 'Your choices',
    body: (
      <>
        <Points>
          <li>See and correct your details on the Account page.</li>
          <li>Download every expense and payment in your circles as a CSV file from the Account page.</li>
          <li>Leave a circle once you are settled up in it.</li>
          <li>Delete your account, as described above.</li>
        </Points>
        <p>If you want something that the app does not let you do yourself, ask us.</p>
      </>
    ),
  },
  {
    id: 'security',
    title: 'How we protect it',
    body: (
      <p>
        Passwords and sign-in tokens are stored only as hashes. A public deployment of Barabar is served over an
        encrypted connection, and its database cannot be reached from the internet. Each person can see only the
        circles they are in. No system is perfectly secure, so please choose a password you do not use anywhere else.
      </p>
    ),
  },
  {
    id: 'age',
    title: 'Age',
    body: <p>Barabar is for people aged 18 or over. Please do not create an account if you are younger.</p>,
  },
  {
    id: 'changes',
    title: 'Changes to this policy',
    body: (
      <p>
        If what we store or do with it changes, this page changes first, and the date at the top changes with it.
      </p>
    ),
  },
]

export function PrivacyPage() {
  return (
    <LegalPage
      title="Privacy policy"
      summary="Barabar stores what it needs to keep your shared expenses, and nothing more. It has no adverts, no tracking, and it never handles your money."
      sections={sections}
      other={{ to: '/terms', label: 'Terms of use' }}
    />
  )
}
