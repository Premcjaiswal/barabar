import { ChartColumn, History, House, LayoutGrid, Users } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'

export interface NavItem {
  to: string
  label: string
  icon: LucideIcon
}

/**
 * The shell's navigation. An item is added here in the phase that builds its page, never
 * before, so the app has no links that lead nowhere (docs/UI_UX_SPECIFICATION.md section 3).
 *
 * Phase 3 added Circles; Phase 6 added Overview (replacing the earlier Home) and Activity.
 * Phase 7 added Insights.
 */
export const navItems: NavItem[] = [
  { to: '/overview', label: 'Overview', icon: House },
  { to: '/circles', label: 'Circles', icon: Users },
  { to: '/activity', label: 'Activity', icon: History },
  { to: '/insights', label: 'Insights', icon: ChartColumn },
]

/** Extra items that exist only in a development build. */
export const devNavItems: NavItem[] = import.meta.env.DEV
  ? [{ to: '/dev/components', label: 'Components', icon: LayoutGrid }]
  : []
