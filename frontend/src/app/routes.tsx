import { lazy, Suspense } from 'react'
import type { RouteObject } from 'react-router-dom'
import { Skeleton } from '../components/primitives'
import { AnonymousOnly, RequireAuth } from '../features/auth/guards'
import { AccountPage, GoodbyePage } from '../features/account/AccountPage'
import { ActivityPage } from '../features/activity/ActivityPage'
import { LoginPage } from '../features/auth/LoginPage'
import { ForgotPasswordPage, ResetPasswordPage } from '../features/auth/PasswordPages'
import { RegisterPage } from '../features/auth/RegisterPage'
import { VerifyEmailPage } from '../features/auth/VerifyEmailPage'
import { CircleDetailPage } from '../features/circles/CircleDetailPage'
import { CircleSettingsPage } from '../features/circles/CircleSettingsPage'
import { CirclesPage } from '../features/circles/CirclesPage'
import { JoinPage } from '../features/circles/JoinPage'
import { AllExpensesPage, CircleExpensesPage } from '../features/expenses/ExpensesPages'
import { InsightsPage } from '../features/insights/InsightsPage'
import { LandingPage } from '../features/landing/LandingPage'
import { PrivacyPage } from '../features/legal/PrivacyPage'
import { TermsPage } from '../features/legal/TermsPage'
import { OverviewPage } from '../features/overview/OverviewPage'
import { RecurringPage } from '../features/recurring/RecurringPage'
import { AppShell } from './AppShell'
import { Root } from './Root'
import { ErrorPage, NotFoundPage } from './SystemPages'

// Loaded only in development; the import is removed from production bundles.
const ComponentGallery = import.meta.env.DEV ? lazy(() => import('../features/dev/ComponentGallery')) : null

const devRoutes: RouteObject[] = ComponentGallery
  ? [
      {
        path: 'dev/components',
        element: (
          <Suspense fallback={<Skeleton className="h-10 w-1/2" />}>
            <ComponentGallery />
          </Suspense>
        ),
      },
    ]
  : []

/**
 * Every route in the app. New pages are added here in the phase that builds them.
 * "/" is the public landing page; it sends a signed-in visitor on to their overview.
 */
export const routes: RouteObject[] = [
  {
    element: <Root />,
    errorElement: <ErrorPage />,
    children: [
      {
        element: <RequireAuth />,
        children: [
          {
            element: <AppShell />,
            children: [
              { path: 'overview', element: <OverviewPage /> },
              { path: 'circles', element: <CirclesPage /> },
              { path: 'circles/:circleId', element: <CircleDetailPage /> },
              { path: 'circles/:circleId/expenses', element: <CircleExpensesPage /> },
              { path: 'expenses', element: <AllExpensesPage /> },
              { path: 'circles/:circleId/recurring', element: <RecurringPage /> },
              { path: 'activity', element: <ActivityPage /> },
              { path: 'insights', element: <InsightsPage /> },
              { path: 'account', element: <AccountPage /> },
              { path: 'circles/:circleId/settings', element: <CircleSettingsPage /> },
              ...devRoutes,
            ],
          },
        ],
      },
      {
        element: <AnonymousOnly />,
        children: [
          { path: 'login', element: <LoginPage /> },
          { path: 'register', element: <RegisterPage /> },
        ],
      },
      // Public pages, the same for everyone.
      { index: true, element: <LandingPage /> },
      { path: 'privacy', element: <PrivacyPage /> },
      { path: 'terms', element: <TermsPage /> },
      { path: 'goodbye', element: <GoodbyePage /> },
      // Reachable signed in or out: the emailed links may be opened in either state.
      { path: 'forgot-password', element: <ForgotPasswordPage /> },
      { path: 'reset-password', element: <ResetPasswordPage /> },
      { path: 'verify-email', element: <VerifyEmailPage /> },
      { path: 'join', element: <JoinPage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]
