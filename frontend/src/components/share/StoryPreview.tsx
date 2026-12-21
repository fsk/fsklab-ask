import { useRef, useState } from 'react'
import { ExternalLink, Maximize2 } from 'lucide-react'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { cn, displayHost } from '@/lib/utils'

export function ExpandableStoryPreview({
  src,
  alt,
  className,
  children,
  linkUrl,
  linkTop = 76.5,
}: {
  src: string | null | undefined
  alt: string
  className?: string
  children?: React.ReactNode
  linkUrl?: string
  linkTop?: number
}) {
  const [open, setOpen] = useState(false)
  const triggerRef = useRef<HTMLButtonElement>(null)
  const linkLabel = linkUrl ? displayHost(linkUrl) : ''

  return (
    <>
      <div className={cn('relative w-fit max-w-full', className)}>
        <button
          ref={triggerRef}
          type="button"
          disabled={!src}
          onClick={() => setOpen(true)}
          aria-label={`${alt}. Büyütmek için aç`}
          aria-haspopup="dialog"
          className="story-preview group relative block w-full overflow-hidden rounded-[22px] bg-secondary shadow-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-default"
          style={{ aspectRatio: '9 / 16' }}
        >
          {src && <img src={src} alt={alt} width={1080} height={1920} className="size-full object-cover" />}
          {children}
          {src && (
            <span className="absolute bottom-2 right-2 inline-flex size-8 items-center justify-center rounded-full bg-black/55 text-white" aria-hidden>
              <Maximize2 className="size-4" />
            </span>
          )}
        </button>
        {src && linkUrl && (
          <a
            href={linkUrl}
            target="_blank"
            rel="noopener noreferrer"
            aria-label={`${linkLabel} adresini aç`}
            title={linkUrl}
            className="absolute left-[8%] right-[8%] z-10 h-[5%] rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            style={{ top: `${linkTop}%` }}
          >
            <span className="sr-only">{linkLabel}</span>
          </a>
        )}
      </div>
      {src && linkUrl && (
        <a
          href={linkUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="mt-2 inline-flex min-h-9 max-w-full items-center gap-1.5 break-all px-2 text-center text-sm font-semibold text-brand underline-offset-4 hover:underline"
        >
          <ExternalLink className="size-3.5 shrink-0" aria-hidden />
          {linkLabel}
        </a>
      )}

      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent
          onCloseAutoFocus={(event) => {
            event.preventDefault()
            triggerRef.current?.focus({ preventScroll: true })
          }}
          className="inset-0 max-h-dvh rounded-none border-0 bg-black/95 p-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] pt-[max(0.75rem,env(safe-area-inset-top))] text-white sm:inset-auto sm:left-1/2 sm:top-1/2 sm:max-h-[96dvh] sm:w-auto sm:max-w-[96vw] sm:-translate-x-1/2 sm:-translate-y-1/2 sm:rounded-3xl [&_button[aria-label=Kapat]]:text-white">
          <DialogHeader className="sr-only">
            <DialogTitle>Büyütülmüş hikâye önizlemesi</DialogTitle>
            <DialogDescription>{alt}</DialogDescription>
          </DialogHeader>
          {src && (
            <div className="flex min-h-0 flex-col items-center gap-2">
              <div className="relative mx-auto min-h-0" style={{ aspectRatio: '9 / 16', height: linkUrl ? 'calc(100dvh - 5rem - env(safe-area-inset-top) - env(safe-area-inset-bottom))' : 'calc(100dvh - 2rem - env(safe-area-inset-top) - env(safe-area-inset-bottom))', maxWidth: '100%' }}>
                <img
                  src={src}
                  alt={alt}
                  width={1080}
                  height={1920}
                  className="size-full rounded-2xl object-contain"
                />
                {linkUrl && (
                  <a
                    href={linkUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    aria-label={`${linkLabel} adresini aç`}
                    title={linkUrl}
                    className="absolute left-[8%] right-[8%] h-[5%] rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-white"
                    style={{ top: `${linkTop}%` }}
                  >
                    <span className="sr-only">{linkLabel}</span>
                  </a>
                )}
              </div>
              {linkUrl && (
                <a
                  href={linkUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex min-h-9 items-center gap-1.5 break-all text-sm font-semibold text-white underline underline-offset-4"
                >
                  <ExternalLink className="size-3.5 shrink-0" aria-hidden />
                  {linkLabel}
                </a>
              )}
            </div>
          )}
        </DialogContent>
      </Dialog>
    </>
  )
}
