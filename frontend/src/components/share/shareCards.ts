import { displayHost } from '@/lib/utils'

export type ShareFormat = 'INSTAGRAM_STORY' | 'INSTAGRAM_POST' | 'THREADS' | 'X' | 'WHATSAPP_STATUS'
export type ShareTheme = 'MINIMAL_LIGHT' | 'MIDNIGHT_DARK' | 'PASTEL_GRADIENT' | 'RETRO' | 'NEWSPAPER'
export type ShareType = 'PROFILE_INVITATION' | 'QUESTION' | 'QUESTION_ANSWER' | 'SELECTED_MESSAGES' | 'CONVERSATION'

export const FORMATS: { value: ShareFormat; label: string; width: number; height: number; hint: string }[] = [
  { value: 'INSTAGRAM_STORY', label: 'Instagram Hikâye', width: 1080, height: 1920, hint: '1080 × 1920' },
  { value: 'INSTAGRAM_POST', label: 'Instagram Gönderi', width: 1080, height: 1350, hint: '1080 × 1350' },
  { value: 'THREADS', label: 'Threads', width: 1080, height: 1350, hint: '1080 × 1350' },
  { value: 'X', label: 'X / Twitter', width: 1600, height: 900, hint: '1600 × 900' },
  { value: 'WHATSAPP_STATUS', label: 'WhatsApp Durum', width: 1080, height: 1920, hint: '1080 × 1920' },
]

export const THEMES: { value: ShareTheme; label: string; swatch: string }[] = [
  { value: 'MINIMAL_LIGHT', label: 'Minimal Light', swatch: '#f7f4ef' },
  { value: 'MIDNIGHT_DARK', label: 'Midnight Dark', swatch: '#111318' },
  { value: 'PASTEL_GRADIENT', label: 'Pastel Gradient', swatch: 'linear-gradient(135deg,#ffd6e0,#d9e8ff)' },
  { value: 'RETRO', label: 'Retro', swatch: '#f2c14e' },
  { value: 'NEWSPAPER', label: 'Newspaper', swatch: '#efe9dc' },
]

export interface CardMessage {
  id: string
  author: string
  text: string
  owner: boolean
}

export interface CardInput {
  username: string
  displayName: string
  profileUrl: string
  type: ShareType
  invitationText?: string
  messages: CardMessage[]
  format: ShareFormat
  theme: ShareTheme
}

interface ThemeStyle {
  background: (ctx: CanvasRenderingContext2D, w: number, h: number) => void
  text: string
  muted: string
  accent: string
  bubble: string
  bubbleText: string
  ownerBubble: string
  ownerText: string
  bubbleBorder?: string
  font: 'sans' | 'serif'
  radius: number
  brand: string
  decoration?: (ctx: CanvasRenderingContext2D, w: number, h: number) => void
}

const SANS = '"Noto Sans", sans-serif'
const SERIF = '"Noto Serif", serif'

const themeStyles: Record<ShareTheme, ThemeStyle> = {
  MINIMAL_LIGHT: {
    background: (ctx, w, h) => {
      ctx.fillStyle = '#f7f4ef'
      ctx.fillRect(0, 0, w, h)
    },
    text: '#1c1917',
    muted: '#6f675f',
    accent: '#d94f38',
    bubble: '#ffffff',
    bubbleText: '#1c1917',
    ownerBubble: '#1c1917',
    ownerText: '#ffffff',
    bubbleBorder: '#e5ded3',
    font: 'sans',
    radius: 44,
    brand: '#6f675f',
  },
  MIDNIGHT_DARK: {
    background: (ctx, w, h) => {
      ctx.fillStyle = '#111318'
      ctx.fillRect(0, 0, w, h)
      const glow = ctx.createRadialGradient(w * 0.8, h * 0.1, 10, w * 0.8, h * 0.1, w * 0.9)
      glow.addColorStop(0, 'rgba(255, 116, 92, 0.18)')
      glow.addColorStop(1, 'rgba(255, 116, 92, 0)')
      ctx.fillStyle = glow
      ctx.fillRect(0, 0, w, h)
    },
    text: '#f4f1ec',
    muted: '#a5a19a',
    accent: '#ff8068',
    bubble: '#1e2128',
    bubbleText: '#f4f1ec',
    ownerBubble: '#f4f1ec',
    ownerText: '#111318',
    bubbleBorder: '#30343d',
    font: 'sans',
    radius: 44,
    brand: '#a5a19a',
  },
  PASTEL_GRADIENT: {
    background: (ctx, w, h) => {
      const gradient = ctx.createLinearGradient(0, 0, w, h)
      gradient.addColorStop(0, '#ffe1e8')
      gradient.addColorStop(0.5, '#f3e5ff')
      gradient.addColorStop(1, '#d8ecff')
      ctx.fillStyle = gradient
      ctx.fillRect(0, 0, w, h)
    },
    text: '#3b2a44',
    muted: '#6f5b78',
    accent: '#b0417a',
    bubble: 'rgba(255,255,255,0.82)',
    bubbleText: '#3b2a44',
    ownerBubble: '#6c4aa0',
    ownerText: '#ffffff',
    font: 'sans',
    radius: 56,
    brand: '#6f5b78',
  },
  RETRO: {
    background: (ctx, w, h) => {
      ctx.fillStyle = '#f2c14e'
      ctx.fillRect(0, 0, w, h)
    },
    text: '#2b2118',
    muted: '#5a4632',
    accent: '#c2410c',
    bubble: '#fff8e7',
    bubbleText: '#2b2118',
    ownerBubble: '#2f6f6a',
    ownerText: '#fff8e7',
    bubbleBorder: '#2b2118',
    font: 'sans',
    radius: 24,
    brand: '#5a4632',
    decoration: (ctx, w, h) => {
      ctx.save()
      ctx.strokeStyle = 'rgba(43, 33, 24, 0.18)'
      ctx.lineWidth = 6
      ctx.strokeRect(36, 36, w - 72, h - 72)
      ctx.restore()
    },
  },
  NEWSPAPER: {
    background: (ctx, w, h) => {
      ctx.fillStyle = '#efe9dc'
      ctx.fillRect(0, 0, w, h)
    },
    text: '#171717',
    muted: '#4b4b4b',
    accent: '#171717',
    bubble: '#efe9dc',
    bubbleText: '#171717',
    ownerBubble: '#efe9dc',
    ownerText: '#171717',
    bubbleBorder: '#171717',
    font: 'serif',
    radius: 4,
    brand: '#4b4b4b',
    decoration: (ctx, w) => {
      ctx.save()
      ctx.fillStyle = '#171717'
      ctx.fillRect(80, 0, w - 160, 0)
      ctx.restore()
    },
  },
}

let fontsReady: Promise<void> | null = null

export function loadShareFonts() {
  if (!fontsReady) {
    fontsReady = Promise.all([
      document.fonts.load('400 40px "Noto Sans"'),
      document.fonts.load('700 40px "Noto Sans"'),
      document.fonts.load('400 40px "Noto Serif"'),
      document.fonts.load('700 40px "Noto Serif"'),
    ]).then(() => undefined).catch(() => undefined)
  }
  return fontsReady
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  const radius = Math.min(r, w / 2, h / 2)
  ctx.beginPath()
  ctx.moveTo(x + radius, y)
  ctx.lineTo(x + w - radius, y)
  ctx.quadraticCurveTo(x + w, y, x + w, y + radius)
  ctx.lineTo(x + w, y + h - radius)
  ctx.quadraticCurveTo(x + w, y + h, x + w - radius, y + h)
  ctx.lineTo(x + radius, y + h)
  ctx.quadraticCurveTo(x, y + h, x, y + h - radius)
  ctx.lineTo(x, y + radius)
  ctx.quadraticCurveTo(x, y, x + radius, y)
  ctx.closePath()
}

function wrapText(ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string[] {
  const lines: string[] = []
  const paragraphs = text.replace(/\r/g, '').split('\n')
  for (const paragraph of paragraphs) {
    const words = paragraph.split(/\s+/).filter(Boolean)
    if (words.length === 0) {
      lines.push('')
      continue
    }
    let current = ''
    for (const word of words) {
      const candidate = current ? `${current} ${word}` : word
      if (ctx.measureText(candidate).width <= maxWidth) {
        current = candidate
        continue
      }
      if (current) lines.push(current)
      let rest = word
      while (ctx.measureText(rest).width > maxWidth && rest.length > 1) {
        let cut = rest.length
        while (cut > 1 && ctx.measureText(rest.slice(0, cut)).width > maxWidth) cut--
        lines.push(rest.slice(0, cut))
        rest = rest.slice(cut)
      }
      current = rest
    }
    if (current) lines.push(current)
  }
  return lines
}

interface Block {
  kind: 'message' | 'invitation'
  author: string
  owner: boolean
  lines: string[]
  continued: boolean
  height: number
}

export async function renderShareCards(input: CardInput): Promise<HTMLCanvasElement[]> {
  await loadShareFonts()
  const format = FORMATS.find((item) => item.value === input.format) ?? FORMATS[0]
  const theme = themeStyles[input.theme]
  const { width, height } = format
  const landscape = width > height
  const scale = landscape ? 1.15 : width / 1080
  const fontFamily = theme.font === 'serif' ? SERIF : SANS

  const baseMargin = landscape ? 90 : 88
  const marginScale = landscape ? 1 : scale
  const margin = Math.round(baseMargin * marginScale)
  const tallFormat = input.format === 'INSTAGRAM_STORY' || input.format === 'WHATSAPP_STATUS'
  const portraitHeaderHeight = Math.round((tallFormat ? 330 : 240) * scale)
  const headerHeight = landscape ? 150 : portraitHeaderHeight
  const footerHeight = landscape ? 120 : Math.round(190 * scale)
  const contentTop = headerHeight
  const contentBottom = height - footerHeight
  const availableHeight = contentBottom - contentTop

  const portraitBodySize = input.type === 'PROFILE_INVITATION' ? 64 : 42
  const bodySize = Math.round((landscape ? 34 : portraitBodySize) * scale)
  const lineHeight = Math.round(bodySize * 1.38)
  const authorSize = Math.round((landscape ? 22 : 28) * scale)
  const bubblePaddingX = Math.round(40 * scale)
  const bubblePaddingY = Math.round(32 * scale)
  const gap = Math.round(28 * scale)
  const contentWidth = landscape ? Math.round(width * 0.72) : width - margin * 2
  const contentX = Math.round((width - contentWidth) / 2)
  const bubbleWidth = contentWidth - Math.round(contentWidth * 0.08)
  const textWidth = bubbleWidth - bubblePaddingX * 2

  const measure = document.createElement('canvas').getContext('2d')!
  measure.font = `400 ${bodySize}px ${fontFamily}`

  const maxLinesPerBubble = Math.max(3, Math.floor((availableHeight - bubblePaddingY * 2 - authorSize - 20) / lineHeight))

  const source: { kind: Block['kind']; author: string; owner: boolean; text: string }[] =
    input.type === 'PROFILE_INVITATION'
      ? [{ kind: 'invitation', author: input.displayName, owner: false, text: input.invitationText || 'Bana anonim olarak bir şey sor...' }]
      : input.messages.map((message) => ({ kind: 'message', author: message.author, owner: message.owner, text: message.text }))

  const blocks: Block[] = []
  for (const item of source) {
    const lines = wrapText(measure, item.text, item.kind === 'invitation' ? contentWidth - 40 : textWidth)
    for (let index = 0; index < lines.length; index += maxLinesPerBubble) {
      const chunk = lines.slice(index, index + maxLinesPerBubble)
      const heightOfBlock = item.kind === 'invitation'
        ? chunk.length * lineHeight + Math.round(120 * scale)
        : bubblePaddingY * 2 + authorSize + Math.round(18 * scale) + chunk.length * lineHeight
      blocks.push({
        kind: item.kind,
        author: item.author,
        owner: item.owner,
        lines: chunk,
        continued: index > 0,
        height: heightOfBlock,
      })
    }
  }

  const pages: Block[][] = []
  let current: Block[] = []
  let used = 0
  for (const block of blocks) {
    const needed = block.height + (current.length ? gap : 0)
    if (current.length && used + needed > availableHeight) {
      pages.push(current)
      current = []
      used = 0
    }
    current.push(block)
    used += block.height + (current.length > 1 ? gap : 0)
  }
  if (current.length || pages.length === 0) pages.push(current)

  return pages.map((pageBlocks, pageIndex) => {
    const canvas = document.createElement('canvas')
    canvas.width = width
    canvas.height = height
    const ctx = canvas.getContext('2d')!
    ctx.textBaseline = 'alphabetic'
    theme.background(ctx, width, height)
    theme.decoration?.(ctx, width, height)

    if (input.theme === 'RETRO') {
      ctx.save()
      ctx.fillStyle = 'rgba(43, 33, 24, 0.9)'
      roundRect(ctx, margin + 10, headerHeight - Math.round(120 * scale) + 10, Math.round(230 * scale), Math.round(74 * scale), 12)
      ctx.restore()
    }

    // Header
    const logoSize = Math.round(64 * scale)
    const portraitHeaderY = Math.round((tallFormat ? 190 : 90) * scale)
    const headerY = landscape ? 48 : portraitHeaderY
    ctx.fillStyle = theme.accent
    roundRect(ctx, margin, headerY, logoSize, logoSize, Math.round(18 * scale))
    ctx.fill()
    ctx.fillStyle = input.theme === 'NEWSPAPER' ? '#efe9dc' : '#ffffff'
    ctx.font = `700 ${Math.round(42 * scale)}px ${SERIF}`
    ctx.textAlign = 'center'
    ctx.fillText('?', margin + logoSize / 2, headerY + logoSize * 0.72)
    ctx.textAlign = 'left'
    ctx.fillStyle = theme.text
    ctx.font = `700 ${Math.round(36 * scale)}px ${fontFamily}`
    ctx.fillText('ask', margin + logoSize + Math.round(20 * scale), headerY + logoSize * 0.68)

    ctx.textAlign = 'right'
    ctx.font = `700 ${Math.round(32 * scale)}px ${fontFamily}`
    ctx.fillStyle = theme.text
    ctx.fillText(`@${input.username}`, width - margin, headerY + logoSize * 0.68)
    ctx.textAlign = 'left'

    if (input.theme === 'NEWSPAPER') {
      ctx.fillStyle = theme.text
      ctx.fillRect(margin, headerY + logoSize + Math.round(28 * scale), width - margin * 2, Math.max(3, Math.round(5 * scale)))
      ctx.fillRect(margin, headerY + logoSize + Math.round(40 * scale), width - margin * 2, Math.max(1, Math.round(2 * scale)))
      ctx.textAlign = 'center'
      ctx.font = `700 ${Math.round(22 * scale)}px ${SERIF}`
      ctx.fillStyle = theme.muted
      ctx.fillText('ANONİM SORULAR GAZETESİ', width / 2, headerY + logoSize + Math.round(82 * scale))
      ctx.textAlign = 'left'
    }

    if (pages.length > 1) {
      ctx.textAlign = 'right'
      ctx.font = `400 ${Math.round(24 * scale)}px ${fontFamily}`
      ctx.fillStyle = theme.muted
      ctx.fillText(`${pageIndex + 1} / ${pages.length}`, width - margin, contentTop - Math.round(18 * scale))
      ctx.textAlign = 'left'
    }

    const total = pageBlocks.reduce((sum, block, index) => sum + block.height + (index ? gap : 0), 0)
    let y = contentTop + Math.max(0, Math.round((availableHeight - total) / 2))

    for (const block of pageBlocks) {
      if (block.kind === 'invitation') {
        ctx.textAlign = 'center'
        ctx.fillStyle = theme.muted
        ctx.font = `700 ${Math.round(28 * scale)}px ${fontFamily}`
        ctx.fillText(`${input.displayName} sana soruyor`, width / 2, y + Math.round(40 * scale))
        ctx.fillStyle = theme.text
        ctx.font = `700 ${bodySize}px ${theme.font === 'serif' ? SERIF : SERIF}`
        block.lines.forEach((line, index) => {
          ctx.fillText(line, width / 2, y + Math.round(110 * scale) + index * lineHeight)
        })
        const after = y + Math.round(110 * scale) + block.lines.length * lineHeight + Math.round(20 * scale)
        ctx.fillStyle = theme.accent
        ctx.font = `400 ${Math.round(32 * scale)}px ${fontFamily}`
        ctx.fillText('Anonim olarak yaz', width / 2, after)
        ctx.textAlign = 'left'
      } else {
        const x = block.owner ? contentX + contentWidth - bubbleWidth : contentX
        if (input.theme === 'RETRO') {
          ctx.fillStyle = '#2b2118'
          roundRect(ctx, x + 10 * scale, y + 10 * scale, bubbleWidth, block.height, theme.radius)
          ctx.fill()
        }
        ctx.fillStyle = block.owner ? theme.ownerBubble : theme.bubble
        roundRect(ctx, x, y, bubbleWidth, block.height, theme.radius)
        ctx.fill()
        const outlinedTheme = input.theme === 'NEWSPAPER' || input.theme === 'RETRO'
        const borderColor = theme.bubbleBorder
        const drawBorder = Boolean(borderColor) && (!block.owner || outlinedTheme)
        if (drawBorder && borderColor) {
          ctx.strokeStyle = borderColor
          ctx.lineWidth = outlinedTheme ? Math.max(3, 4 * scale) : Math.max(2, 2 * scale)
          ctx.stroke()
        }
        if (input.theme === 'NEWSPAPER' && block.owner) {
          ctx.fillStyle = 'rgba(23,23,23,0.06)'
          ctx.fill()
        }
        let ownerAuthorColor = 'rgba(255,255,255,0.78)'
        if (input.theme === 'NEWSPAPER') {
          ownerAuthorColor = theme.accent
        } else if (input.theme === 'MIDNIGHT_DARK') {
          ownerAuthorColor = '#b23a26'
        }
        ctx.fillStyle = block.owner ? ownerAuthorColor : theme.accent
        const minimalOwner = block.owner && input.theme === 'MINIMAL_LIGHT'
        if (minimalOwner) ctx.fillStyle = '#f0b4a6'
        ctx.font = `700 ${authorSize}px ${fontFamily}`
        const author = block.continued ? `${block.author} · devamı` : block.author
        ctx.fillText(author, x + bubblePaddingX, y + bubblePaddingY + authorSize)

        ctx.fillStyle = block.owner ? theme.ownerText : theme.bubbleText
        ctx.font = `400 ${bodySize}px ${fontFamily}`
        const textStart = y + bubblePaddingY + authorSize + Math.round(18 * scale) + bodySize
        block.lines.forEach((line, index) => {
          ctx.fillText(line, x + bubblePaddingX, textStart + index * lineHeight)
        })
      }
      y += block.height + gap
    }

    // Footer
    const portraitFooterOffset = Math.round((tallFormat ? 190 : 86) * scale)
    const footerY = landscape ? height - 52 : height - portraitFooterOffset
    ctx.fillStyle = theme.text
    ctx.font = `700 ${Math.round(30 * scale)}px ${fontFamily}`
    ctx.textAlign = 'left'
    ctx.fillText(displayHost(input.profileUrl), margin, footerY)
    ctx.fillStyle = theme.brand
    ctx.font = `400 ${Math.round(22 * scale)}px ${fontFamily}`
    ctx.textAlign = 'right'
    ctx.fillText('An experiment by FSK Lab', width - margin, footerY)
    ctx.textAlign = 'left'

    return canvas
  })
}

export function canvasToBlob(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('Görsel oluşturulamadı'))), 'image/png')
  })
}
