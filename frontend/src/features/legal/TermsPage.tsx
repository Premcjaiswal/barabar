import { ContactLine, LegalPage, Points } from './LegalLayout'
import type { LegalSection } from './LegalLayout'

const sections: LegalSection[] = [
  {
    id: 'what',
    title: 'What Barabar is',
    body: (
      <>
        <p>
          Barabar is a shared ledger. The people in a circle record who paid for what, and Barabar works out who owes
          whom. It is a student project, built and run by a small college team, and it is free to use.
        </p>
        <p>
          Barabar does not move money. Recording a payment in Barabar notes that a payment was made somewhere else; it
          does not make one. Barabar is not a bank, a wallet or a payment service, and it cannot make anyone pay what
          a circle says they owe.
        </p>
        <p>By creating an account or using Barabar you agree to these terms.</p>
      </>
    ),
  },
  {
    id: 'account',
    title: 'Your account',
    body: (
      <Points>
        <li>You must be 18 or older.</li>
        <li>Use your own name and an email address that is yours.</li>
        <li>Keep your password to yourself. What is done from your account is treated as done by you.</li>
        <li>Tell us if you think someone else has got into your account.</li>
      </Points>
    ),
  },
  {
    id: 'circles',
    title: 'Your circles and what you record',
    body: (
      <>
        <p>
          What a circle holds is written by its members. You are responsible for what you record: the amounts, who
          paid, and how it is split. Barabar does the arithmetic on what it is given and does not check that an
          expense really happened.
        </p>
        <p>
          Everyone in a circle can see everything in it, and a history is kept of who added, changed or deleted what.
          An admin of a circle can change its details, remove people and delete the circle.
        </p>
        <p>
          You may add a person to a circle by name before they have an account. Only add people who know about it, and
          do not record anything about anyone that they would not expect the circle to see.
        </p>
        <p>
          What you record stays yours. You give us permission to store it and show it to the members of the circle,
          which is what running Barabar needs, and nothing more.
        </p>
      </>
    ),
  },
  {
    id: 'rules',
    title: 'What you must not do',
    body: (
      <Points>
        <li>Use Barabar for anything unlawful, or to harass, threaten or mislead anyone.</li>
        <li>Try to see or change a circle you are not a member of.</li>
        <li>Try to break, overload or get around the security of the service.</li>
        <li>Create accounts or send requests by automated means.</li>
        <li>Pretend to be someone else.</li>
      </Points>
    ),
  },
  {
    id: 'service',
    title: 'The service as it is',
    body: (
      <>
        <p>
          Barabar is offered as it is. We work to keep it correct and available, and its arithmetic is tested
          thoroughly, but we do not promise that it will always be available or free of mistakes. It may change, and
          it may stop.
        </p>
        <p>
          Do not rely on Barabar as your only record of anything important. You can download your circles' expenses
          and payments as a file from the Account page at any time.
        </p>
      </>
    ),
  },
  {
    id: 'ending',
    title: 'Ending your use',
    body: (
      <>
        <p>
          You can stop using Barabar and delete your account whenever you like, from the Account page. The privacy
          policy explains what deleting erases and what stays in your circles.
        </p>
        <p>
          We may suspend or close an account that breaks these terms or puts other people or the service at risk. If
          Barabar is going to be shut down, we will give notice on this site so that you can download your records
          first.
        </p>
      </>
    ),
  },
  {
    id: 'liability',
    title: 'Our responsibility to you',
    body: (
      <>
        <p>
          Barabar is free and is run by students. As far as the law allows, we are not responsible for losses that
          come from using it or from not being able to use it, including disagreements between members of a circle
          about what is owed.
        </p>
        <p>Nothing in these terms takes away rights that the law says cannot be taken away.</p>
      </>
    ),
  },
  {
    id: 'law',
    title: 'Law and changes',
    body: (
      <>
        <p>These terms are governed by the laws of India.</p>
        <p>
          If these terms change, this page changes and so does the date at the top. Carrying on using Barabar after a
          change means you accept it.
        </p>
      </>
    ),
  },
  {
    id: 'contact',
    title: 'Contact',
    body: (
      <p>
        <ContactLine />
      </p>
    ),
  },
]

export function TermsPage() {
  return (
    <LegalPage
      title="Terms of use"
      summary="Barabar is a free, shared record of who paid for what. It does not move money, and what a circle holds is what its members put there."
      sections={sections}
      other={{ to: '/privacy', label: 'Privacy policy' }}
    />
  )
}
