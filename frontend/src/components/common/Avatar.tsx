import * as AvatarPrimitive from '@radix-ui/react-avatar'
import { cn, initials } from '@/lib/utils'

const sizes = {
  sm: 'size-8 text-xs',
  md: 'size-11 text-sm',
  lg: 'size-16 text-xl',
  xl: 'size-24 text-3xl sm:size-28',
}

export function UserAvatar({
  src,
  name,
  size = 'md',
  className,
  anonymous = false,
}: {
  src?: string | null
  name: string
  size?: keyof typeof sizes
  className?: string
  anonymous?: boolean
}) {
  return (
    <AvatarPrimitive.Root
      className={cn(
        'relative inline-flex shrink-0 select-none items-center justify-center overflow-hidden rounded-full ring-1 ring-border',
        sizes[size],
        anonymous ? 'bg-accent text-accent-foreground' : 'bg-secondary text-foreground',
        className,
      )}
    >
      {src && !anonymous && (
        <AvatarPrimitive.Image
          src={src}
          alt={`${name} profil fotoğrafı`}
          className="size-full object-cover"
          referrerPolicy="no-referrer"
        />
      )}
      <AvatarPrimitive.Fallback className="flex size-full items-center justify-center font-semibold" delayMs={src && !anonymous ? 300 : 0}>
        {anonymous ? (
          <span aria-hidden className="font-serif">?</span>
        ) : (
          <span aria-hidden>{initials(name)}</span>
        )}
      </AvatarPrimitive.Fallback>
    </AvatarPrimitive.Root>
  )
}
