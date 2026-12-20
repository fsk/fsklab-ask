import { Link, NavLink, useLocation } from 'react-router-dom'
import { Home, Inbox, LayoutDashboard, ShieldCheck, UserRound } from 'lucide-react'
import { cn } from '@/lib/utils'
import { Logo, ThemeToggle } from '@/components/common/ThemeToggle'
import { useMe } from '@/components/common/Auth'

export function Footer() {
  return (
    <footer className="mx-auto w-full max-w-3xl px-5 pb-[max(1.5rem,env(safe-area-inset-bottom))] pt-10 text-center text-sm text-muted-foreground">
      <nav aria-label="Alt bağlantılar" className="mb-3 flex flex-wrap items-center justify-center gap-x-5 gap-y-2">
        <Link to="/gizlilik" className="hover:text-foreground">Gizlilik</Link>
        <Link to="/kosullar" className="hover:text-foreground">Kullanım koşulları</Link>
        <Link to="/gelen-kutum" className="hover:text-foreground">Anonim gelen kutum</Link>
      </nav>
      <p>An experiment by FSK Lab</p>
    </footer>
  )
}

export function Header() {
  const { data: me } = useMe()
  return (
    <header className="sticky top-0 z-40 border-b border-border/70 bg-background/85 backdrop-blur-xl safe-top">
      <div className="mx-auto flex h-16 w-full max-w-5xl items-center justify-between px-4 sm:px-6">
        <Link to="/" aria-label="Ask ana sayfa" className="rounded-xl">
          <Logo />
        </Link>
        <div className="flex items-center gap-1">
          <ThemeToggle />
          {me?.authenticated ? (
            <Link
              to={me.onboarded ? '/panel' : '/baslangic'}
              className="hidden h-10 items-center gap-2 rounded-full bg-primary px-4 text-sm font-semibold text-primary-foreground sm:inline-flex"
            >
              <LayoutDashboard className="size-4" />
              {me.onboarded ? 'Panelim' : 'Profilini tamamla'}
            </Link>
          ) : (
            <Link
              to="/giris"
              className="hidden h-10 items-center rounded-full bg-primary px-4 text-sm font-semibold text-primary-foreground sm:inline-flex"
            >
              Giriş yap
            </Link>
          )}
        </div>
      </div>
    </header>
  )
}

export function BottomNav() {
  const { data: me } = useMe()
  const location = useLocation()
  const profilePath = me?.profile ? `/${me.profile.username}` : '/baslangic'

  const items = [
    { to: '/', label: 'Ana sayfa', icon: Home, end: true },
    { to: '/gelen-kutum', label: 'Gelen kutu', icon: Inbox },
    ...(me?.authenticated
      ? [
          { to: '/panel', label: 'Panel', icon: LayoutDashboard },
          { to: me.onboarded ? profilePath : '/baslangic', label: 'Profilim', icon: UserRound },
        ]
      : [{ to: '/giris', label: 'Giriş', icon: UserRound }]),
    ...(me?.isAdmin ? [{ to: '/moderasyon', label: 'Moderasyon', icon: ShieldCheck }] : []),
  ]

  return (
    <nav
      aria-label="Mobil gezinme"
      className="fixed inset-x-0 bottom-0 z-40 border-t border-border/80 bg-background/92 backdrop-blur-xl sm:hidden"
      style={{ paddingBottom: 'env(safe-area-inset-bottom)' }}
    >
      <ul className="mx-auto flex max-w-lg items-stretch justify-around px-2">
        {items.map((item) => {
          const Icon = item.icon
          return (
            <li key={item.label} className="flex-1">
              <NavLink
                to={item.to}
                end={'end' in item ? Boolean(item.end) : false}
                className={({ isActive }) =>
                  cn(
                    'flex min-h-16 flex-col items-center justify-center gap-1 text-[11px] font-medium transition-colors',
                    isActive || (item.to !== '/' && location.pathname.startsWith(item.to) && item.to !== profilePath)
                      ? 'text-brand'
                      : 'text-muted-foreground',
                  )
                }
              >
                <Icon className="size-5" aria-hidden />
                <span>{item.label}</span>
              </NavLink>
            </li>
          )
        })}
      </ul>
    </nav>
  )
}

export function AppShell({ children, wide = false }: { children: React.ReactNode; wide?: boolean }) {
  return (
    <div className="flex min-h-dvh flex-col">
      <a
        href="#icerik"
        className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-[100] focus:rounded-full focus:bg-primary focus:px-4 focus:py-2 focus:text-primary-foreground"
      >
        İçeriğe geç
      </a>
      <Header />
      <main id="icerik" className={cn('mx-auto w-full flex-1 px-4 pb-nav pt-6 sm:px-6 sm:pb-10 sm:pt-10', wide ? 'max-w-5xl' : 'max-w-2xl')}>
        {children}
      </main>
      <div className="pb-nav sm:pb-0">
        <Footer />
      </div>
      <BottomNav />
    </div>
  )
}
