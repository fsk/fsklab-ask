import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { AppShell } from '@/components/layout/Layout'
import { useMe } from '@/components/common/Auth'
import { Skeleton } from '@/components/ui/form'
import { LandingPage } from '@/pages/LandingPage'
import { ProfilePage } from '@/pages/ProfilePage'
import { ConversationPage } from '@/pages/ConversationPage'
import { DashboardPage } from '@/pages/DashboardPage'
import { OnboardingPage, SettingsPage } from '@/pages/SettingsPage'
import { InboxPage } from '@/pages/InboxPage'
import { LoginPage } from '@/pages/AuthPages'
import { AdminPage } from '@/pages/AdminPage'
import { NotFoundPage, PrivacyPage, TermsPage } from '@/pages/LegalPages'
import { useEffect } from 'react'

function ScrollToTop() {
  const { pathname } = useLocation()
  useEffect(() => {
    window.scrollTo({ top: 0 })
  }, [pathname])
  return null
}

function RequireAuth({ children, requireProfile = true, admin = false }: { children: React.ReactNode; requireProfile?: boolean; admin?: boolean }) {
  const { data: me, isLoading } = useMe()
  const location = useLocation()
  if (isLoading) {
    return (
      <div className="space-y-4" aria-busy="true">
        <Skeleton className="h-16" />
        <Skeleton className="h-40" />
      </div>
    )
  }
  if (!me?.authenticated) {
    return <Navigate to="/giris" replace state={{ from: location.pathname }} />
  }
  if (admin && !me.isAdmin) {
    return <NotFoundPage />
  }
  if (requireProfile && !me.onboarded) {
    return <Navigate to="/baslangic" replace />
  }
  return <>{children}</>
}

export default function App() {
  return (
    <>
      <ScrollToTop />
      <Routes>
        <Route path="/" element={<AppShell wide><LandingPage /></AppShell>} />
        <Route path="/giris" element={<AppShell><LoginPage /></AppShell>} />
        <Route path="/baslangic" element={<AppShell><RequireAuth requireProfile={false}><OnboardingPage /></RequireAuth></AppShell>} />
        <Route path="/panel" element={<AppShell wide><RequireAuth><DashboardPage /></RequireAuth></AppShell>} />
        <Route path="/panel/ayarlar" element={<AppShell><RequireAuth><SettingsPage /></RequireAuth></AppShell>} />
        <Route path="/gelen-kutum" element={<AppShell><InboxPage /></AppShell>} />
        <Route path="/moderasyon" element={<AppShell wide><RequireAuth requireProfile={false} admin><AdminPage /></RequireAuth></AppShell>} />
        <Route path="/gizlilik" element={<AppShell><PrivacyPage /></AppShell>} />
        <Route path="/kosullar" element={<AppShell><TermsPage /></AppShell>} />
        <Route path="/:username" element={<AppShell><ProfilePage /></AppShell>} />
        <Route path="/:username/c/:conversationId" element={<AppShell><ConversationPage /></AppShell>} />
        <Route path="*" element={<AppShell><NotFoundPage /></AppShell>} />
      </Routes>
    </>
  )
}
