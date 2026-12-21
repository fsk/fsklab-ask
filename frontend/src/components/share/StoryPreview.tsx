import { useRef, useState } from 'react'
import { Maximize2 } from 'lucide-react'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { cn } from '@/lib/utils'

export function ExpandableStoryPreview({
  src,
  alt,
  className,
  children,
}: {
  src: string | null | undefined
  alt: string
  className?: string
  children?: React.ReactNode
}) {
  const [open, setOpen] = useState(false)
  const triggerRef = useRef<HTMLButtonElement>(null)

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        disabled={!src}
        onClick={() => setOpen(true)}
        aria-label={`${alt}. Büyütmek için aç`}
        aria-haspopup="dialog"
        className={cn(
          'story-preview group relative block overflow-hidden rounded-[22px] bg-secondary shadow-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 disabled:cursor-default',
          className,
        )}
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
            <img
              src={src}
              alt={alt}
              width={1080}
              height={1920}
              className="mx-auto h-[calc(100dvh-2rem-env(safe-area-inset-top)-env(safe-area-inset-bottom))] w-auto max-w-full rounded-2xl object-contain"
              style={{ aspectRatio: '9 / 16' }}
            />
          )}
        </DialogContent>
      </Dialog>
    </>
  )
}
