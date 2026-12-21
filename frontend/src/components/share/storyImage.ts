import { displayHost } from '@/lib/utils'

export const STORY_WIDTH = 1080
export const STORY_HEIGHT = 1920
export const CUSTOM_TEXT_LIMIT = 100

export type StoryTheme = 'MIDNIGHT' | 'SUNSET' | 'MINIMAL' | 'OCEAN' | 'LAVENDER'

export const STORY_THEMES: { value: StoryTheme; label: string; preview: string; previewText: string }[] = [
  { value: 'MIDNIGHT', label: 'Midnight', preview: 'radial-gradient(circle at 75% 15%, #3a2420 0%, #0b0b0c 48%, #050505 100%)', previewText: '#ffffff' },
  { value: 'SUNSET', label: 'Sunset', preview: 'linear-gradient(160deg, #ff9a3c 0%, #f4547a 52%, #6d3bd1 100%)', previewText: '#ffffff' },
  { value: 'MINIMAL', label: 'Minimal', preview: '#f5f1ea', previewText: '#111111' },
  { value: 'OCEAN', label: 'Ocean', preview: 'linear-gradient(165deg, #062a4f 0%, #0b5f8a 55%, #22b8cf 100%)', previewText: '#ffffff' },
  { value: 'LAVENDER', label: 'Lavender', preview: 'linear-gradient(160deg, #efe8ff 0%, #d9c8fb 55%, #bfa6f2 100%)', previewText: '#2d1b55' },
]

export const STORY_PRESETS = [
  'Bana anonim bir soru sor.',
  'Bana söyleyemediğin bir şey var mı?',
  'Hakkımda gerçekten ne düşünüyorsun?',
  'İlk tanıştığımızda benim hakkımda ne düşündün?',
  'Beni üç kelimeyle anlat.',
  'Bugüne kadar bana soramadığın şeyi sor.',
  'İsmini bilmeyeceğim, rahat ol. 😄',
  'Bir itirafın var mı? 👀',
  'Benimle ilgili unutamadığın bir anın var mı?',
  'Merak ettiğin her şeyi sor.',
]

export const DEFAULT_STORY_TEXT = STORY_PRESETS[0]
export const DEFAULT_SUPPORTING_TEXT = 'Belki de bugüne kadar soramadığın bir şey vardır. 👀'

export const STORY_THEME_KEY = 'ask.story.theme'
export const STORY_TEXT_KEY = 'ask.story.text'

const SANS = '"Noto Sans", "Apple Color Emoji", "Segoe UI Emoji", "Noto Color Emoji", sans-serif'
const SERIF = '"Noto Serif", "Apple Color Emoji", "Segoe UI Emoji", "Noto Color Emoji", serif'

export interface StoryInput {
  username: string
  displayName: string
  profileUrl: string
  avatarUrl?: string | null
  theme: StoryTheme
  text: string
  supportingText?: string
}

export interface StoryAvatar {
  image: CanvasImageSource | null
  status: 'loaded' | 'missing' | 'failed'
}

interface ThemeStyle {
  background: (ctx: CanvasRenderingContext2D) => void
  text: string
  muted: string
  accent: string
  card: string
  cardText: string
  cardMuted: string
  avatarBackground: string
  avatarText: string
  avatarRing: string
  iconText: string
  headlineFont: 'serif' | 'sans'
  cardRadius: number
}

const themes: Record<StoryTheme, ThemeStyle> = {
  MIDNIGHT: {
    background: (ctx) => {
      ctx.fillStyle = '#070708'
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
      const top = ctx.createRadialGradient(860, 220, 20, 860, 220, 760)
      top.addColorStop(0, 'rgba(217, 79, 56, 0.28)')
      top.addColorStop(1, 'rgba(217, 79, 56, 0)')
      ctx.fillStyle = top
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
      const bottom = ctx.createRadialGradient(120, 1650, 20, 120, 1650, 700)
      bottom.addColorStop(0, 'rgba(120, 92, 255, 0.16)')
      bottom.addColorStop(1, 'rgba(120, 92, 255, 0)')
      ctx.fillStyle = bottom
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
    },
    text: '#ffffff',
    muted: 'rgba(255,255,255,0.68)',
    accent: '#ff8068',
    card: '#f7f4ef',
    cardText: '#151311',
    cardMuted: '#6f675f',
    avatarBackground: '#242427',
    avatarText: '#ffffff',
    avatarRing: 'rgba(255,255,255,0.22)',
    iconText: '#2a120d',
    headlineFont: 'serif',
    cardRadius: 56,
  },
  SUNSET: {
    background: (ctx) => {
      const gradient = ctx.createLinearGradient(0, 0, STORY_WIDTH, STORY_HEIGHT)
      gradient.addColorStop(0, '#ff9a3c')
      gradient.addColorStop(0.48, '#f04f78')
      gradient.addColorStop(1, '#6434c9')
      ctx.fillStyle = gradient
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
      const light = ctx.createRadialGradient(240, 420, 10, 240, 420, 620)
      light.addColorStop(0, 'rgba(255, 226, 170, 0.42)')
      light.addColorStop(1, 'rgba(255, 226, 170, 0)')
      ctx.fillStyle = light
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
    },
    text: '#ffffff',
    muted: 'rgba(255,255,255,0.96)',
    accent: '#ffe1a8',
    card: 'rgba(255,255,255,0.94)',
    cardText: '#2a1430',
    cardMuted: '#76566f',
    avatarBackground: 'rgba(255,255,255,0.24)',
    avatarText: '#ffffff',
    avatarRing: 'rgba(255,255,255,0.75)',
    iconText: '#7a2b16',
    headlineFont: 'sans',
    cardRadius: 64,
  },
  MINIMAL: {
    background: (ctx) => {
      ctx.fillStyle = '#f5f1ea'
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
    },
    text: '#111111',
    muted: '#5d5852',
    accent: '#d94f38',
    card: '#ffffff',
    cardText: '#111111',
    cardMuted: '#6b645c',
    avatarBackground: '#e6dfd4',
    avatarText: '#111111',
    avatarRing: '#111111',
    iconText: '#ffffff',
    headlineFont: 'serif',
    cardRadius: 28,
  },
  OCEAN: {
    background: (ctx) => {
      const gradient = ctx.createLinearGradient(0, 0, STORY_WIDTH * 0.4, STORY_HEIGHT)
      gradient.addColorStop(0, '#041f3d')
      gradient.addColorStop(0.55, '#0a5680')
      gradient.addColorStop(1, '#1aa9c4')
      ctx.fillStyle = gradient
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
      const light = ctx.createRadialGradient(820, 520, 10, 820, 520, 720)
      light.addColorStop(0, 'rgba(150, 240, 255, 0.32)')
      light.addColorStop(1, 'rgba(150, 240, 255, 0)')
      ctx.fillStyle = light
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
    },
    text: '#ffffff',
    muted: 'rgba(255,255,255,0.78)',
    accent: '#8ee9f5',
    card: 'rgba(244, 252, 255, 0.96)',
    cardText: '#06283d',
    cardMuted: '#3f6678',
    avatarBackground: 'rgba(255,255,255,0.18)',
    avatarText: '#ffffff',
    avatarRing: 'rgba(190, 244, 255, 0.8)',
    iconText: '#06364a',
    headlineFont: 'sans',
    cardRadius: 56,
  },
  LAVENDER: {
    background: (ctx) => {
      const gradient = ctx.createLinearGradient(0, 0, STORY_WIDTH, STORY_HEIGHT)
      gradient.addColorStop(0, '#f3edff')
      gradient.addColorStop(0.55, '#dbcafb')
      gradient.addColorStop(1, '#b99cf0')
      ctx.fillStyle = gradient
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
      const light = ctx.createRadialGradient(180, 1450, 10, 180, 1450, 620)
      light.addColorStop(0, 'rgba(255, 214, 236, 0.55)')
      light.addColorStop(1, 'rgba(255, 214, 236, 0)')
      ctx.fillStyle = light
      ctx.fillRect(0, 0, STORY_WIDTH, STORY_HEIGHT)
    },
    text: '#2b1952',
    muted: '#5e4a86',
    accent: '#7b4fd1',
    card: 'rgba(255,255,255,0.9)',
    cardText: '#2b1952',
    cardMuted: '#6d5b93',
    avatarBackground: '#ffffff',
    avatarText: '#5b35a6',
    avatarRing: '#ffffff',
    iconText: '#ffffff',
    headlineFont: 'serif',
    cardRadius: 72,
  },
}

export function isStoryTheme(value: string | null): value is StoryTheme {
  return STORY_THEMES.some((theme) => theme.value === value)
}

export function graphemes(text: string) {
  if (typeof Intl !== 'undefined' && typeof Intl.Segmenter === 'function') {
    const segmenter = new Intl.Segmenter('tr', { granularity: 'grapheme' })
    return Array.from(segmenter.segment(text), (part) => part.segment)
  }
  return Array.from(text)
}

export function storyTextLength(text: string) {
  return graphemes(text).length
}

export function sanitizeStoryText(text: string) {
  return text
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/g, '')
    .replace(/\r\n?/g, '\n')
}

export function limitStoryText(text: string, limit = CUSTOM_TEXT_LIMIT) {
  const clean = sanitizeStoryText(text)
  const parts = graphemes(clean)
  return parts.length <= limit ? clean : parts.slice(0, limit).join('')
}

let fontsReady: Promise<void> | null = null

function loadFonts() {
  if (!fontsReady) {
    const fonts = typeof document !== 'undefined' ? document.fonts : undefined
    fontsReady = fonts
      ? Promise.all([
          fonts.load('400 40px "Noto Sans"'),
          fonts.load('700 40px "Noto Sans"'),
          fonts.load('400 40px "Noto Serif"'),
          fonts.load('700 40px "Noto Serif"'),
        ]).then(() => undefined).catch(() => undefined)
      : Promise.resolve()
  }
  return fontsReady
}

const avatarCache = new Map<string, Promise<StoryAvatar>>()
const avatarObjectUrls = new Map<string, string>()

function sameOriginUrl(src: string) {
  try {
    const url = new URL(src, window.location.origin)
    return url.origin === window.location.origin
  } catch {
    return false
  }
}

async function fetchAvatar(src: string): Promise<StoryAvatar> {
  const controller = new AbortController()
  const timer = window.setTimeout(() => controller.abort(), 6000)
  try {
    const response = await fetch(src, {
      signal: controller.signal,
      credentials: sameOriginUrl(src) ? 'same-origin' : 'omit',
      mode: 'cors',
      referrerPolicy: 'no-referrer',
    })
    if (!response.ok) return { image: null, status: 'failed' }
    const blob = await response.blob()
    if (!blob.type.startsWith('image/')) return { image: null, status: 'failed' }
    const objectUrl = URL.createObjectURL(blob)
    const image = new Image()
    image.decoding = 'async'
    image.src = objectUrl
    try {
      await image.decode()
    } catch (error) {
      URL.revokeObjectURL(objectUrl)
      throw error
    }
    avatarObjectUrls.set(src, objectUrl)
    return { image, status: 'loaded' }
  } catch {
    return { image: null, status: 'failed' }
  } finally {
    window.clearTimeout(timer)
  }
}

export function loadStoryAvatar(src?: string | null): Promise<StoryAvatar> {
  if (!src) return Promise.resolve({ image: null, status: 'missing' })
  const cached = avatarCache.get(src)
  if (cached) return cached
  const pending = fetchAvatar(src).then((result) => {
    if (result.status === 'failed') avatarCache.delete(src)
    return result
  })
  avatarCache.set(src, pending)
  return pending
}

export function clearStoryAvatarCache() {
  avatarCache.clear()
  for (const url of avatarObjectUrls.values()) URL.revokeObjectURL(url)
  avatarObjectUrls.clear()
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

export function wrapStoryText(ctx: Pick<CanvasRenderingContext2D, 'measureText'>, text: string, maxWidth: number) {
  const lines: string[] = []
  for (const paragraph of text.split('\n')) {
    const words = paragraph.split(/[ \t]+/).filter(Boolean)
    if (words.length === 0) {
      if (lines.length > 0) lines.push('')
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
      if (ctx.measureText(word).width <= maxWidth) {
        current = word
        continue
      }
      let rest = ''
      for (const part of graphemes(word)) {
        if (rest && ctx.measureText(rest + part).width > maxWidth) {
          lines.push(rest)
          rest = part
        } else {
          rest += part
        }
      }
      current = rest
    }
    if (current) lines.push(current)
  }
  return lines
}

function fitText(
  ctx: CanvasRenderingContext2D,
  text: string,
  maxWidth: number,
  maxHeight: number,
  maxSize: number,
  minSize: number,
  font: (size: number) => string,
  lineHeightRatio: number,
  maxLines: number,
) {
  let size = maxSize
  while (true) {
    ctx.font = font(size)
    const lines = wrapStoryText(ctx, text, maxWidth)
    const lineHeight = size * lineHeightRatio
    const fits = lines.length <= maxLines && lines.length * lineHeight <= maxHeight
    if (fits || size <= minSize) {
      return { size, lines, lineHeight }
    }
    size -= 2
  }
}

function fitSingleLine(ctx: CanvasRenderingContext2D, text: string, maxWidth: number, maxSize: number, minSize: number, font: (size: number) => string) {
  let size = maxSize
  ctx.font = font(size)
  while (size > minSize && ctx.measureText(text).width > maxWidth) {
    size -= 2
    ctx.font = font(size)
  }
  if (ctx.measureText(text).width <= maxWidth) return { text, size }
  const parts = graphemes(text)
  while (parts.length > 1 && ctx.measureText(`${parts.join('')}…`).width > maxWidth) parts.pop()
  return { text: `${parts.join('')}…`, size }
}

function drawAvatar(
  ctx: CanvasRenderingContext2D,
  style: ThemeStyle,
  avatar: StoryAvatar,
  name: string,
  cx: number,
  cy: number,
  radius: number,
) {
  ctx.save()
  ctx.beginPath()
  ctx.arc(cx, cy, radius + 10, 0, Math.PI * 2)
  ctx.strokeStyle = style.avatarRing
  ctx.lineWidth = 6
  ctx.stroke()

  ctx.beginPath()
  ctx.arc(cx, cy, radius, 0, Math.PI * 2)
  ctx.fillStyle = style.avatarBackground
  ctx.fill()
  ctx.clip()

  const image = avatar.image as (CanvasImageSource & { naturalWidth?: number; naturalHeight?: number; width?: number; height?: number }) | null
  let drawn = false
  if (image) {
    try {
      const width = image.naturalWidth || Number(image.width) || radius * 2
      const height = image.naturalHeight || Number(image.height) || radius * 2
      const scale = Math.max((radius * 2) / width, (radius * 2) / height)
      const drawWidth = width * scale
      const drawHeight = height * scale
      ctx.drawImage(image, cx - drawWidth / 2, cy - drawHeight / 2, drawWidth, drawHeight)
      drawn = true
    } catch {
      drawn = false
    }
  }
  if (!drawn) {
    const initial = graphemes(name.trim())[0]
    ctx.fillStyle = style.avatarText
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    if (initial && /\p{L}|\p{N}/u.test(initial)) {
      ctx.font = `700 ${Math.round(radius * 0.9)}px ${SERIF}`
      ctx.fillText(initial.toLocaleUpperCase('tr-TR'), cx, cy + radius * 0.04)
    } else {
      ctx.font = `700 ${Math.round(radius * 1.1)}px ${SERIF}`
      ctx.fillText('?', cx, cy + radius * 0.04)
    }
  }
  ctx.restore()
}

function headlineFor(text: string) {
  const value = text.trim()
  if (value === DEFAULT_STORY_TEXT) return 'Bana anonim\nbir soru sor.'
  return value || DEFAULT_STORY_TEXT
}

export async function renderStoryImage(input: StoryInput, avatarOverride?: StoryAvatar): Promise<HTMLCanvasElement> {
  const [, avatar] = await Promise.all([
    loadFonts(),
    avatarOverride ? Promise.resolve(avatarOverride) : loadStoryAvatar(input.avatarUrl),
  ])
  const style = themes[input.theme] ?? themes.MIDNIGHT
  const canvas = document.createElement('canvas')
  canvas.width = STORY_WIDTH
  canvas.height = STORY_HEIGHT
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('Görsel oluşturulamadı')

  ctx.textBaseline = 'alphabetic'
  style.background(ctx)

  const left = 110
  const contentWidth = STORY_WIDTH - left * 2
  const center = STORY_WIDTH / 2
  const headlineFamily = style.headlineFont === 'serif' ? SERIF : SANS

  // Üst bölüm: Instagram arayüzünün kapladığı alanın altında, sade marka yazısı.
  ctx.textAlign = 'center'
  ctx.fillStyle = style.muted
  ctx.font = `700 40px ${SERIF}`
  ctx.fillText('ask', center, 318)

  drawAvatar(ctx, style, avatar, input.displayName || input.username, center, 470, 104)

  const username = fitSingleLine(ctx, `@${input.username}`, contentWidth, 50, 22, (size) => `700 ${size}px ${SANS}`)
  ctx.font = `700 ${username.size}px ${SANS}`
  ctx.fillStyle = style.text
  ctx.textAlign = 'center'
  ctx.fillText(username.text, center, 666)

  const headline = fitText(
    ctx,
    headlineFor(sanitizeStoryText(input.text)),
    contentWidth,
    400,
    input.theme === 'MINIMAL' ? 118 : 112,
    40,
    (size) => `700 ${size}px ${headlineFamily}`,
    1.12,
    5,
  )
  const editorial = input.theme === 'MINIMAL'
  const headlineTop = editorial ? 820 : 850
  ctx.font = `700 ${headline.size}px ${headlineFamily}`
  ctx.fillStyle = style.text
  ctx.textAlign = editorial ? 'left' : 'center'
  const headlineX = editorial ? left : center
  headline.lines.forEach((line, index) => {
    ctx.fillText(line, headlineX, headlineTop + headline.size + index * headline.lineHeight)
  })
  const headlineBottom = headlineTop + headline.size + (headline.lines.length - 1) * headline.lineHeight

  const accentY = headlineBottom + (editorial ? 58 : 64)
  ctx.fillStyle = style.accent
  if (editorial) {
    ctx.fillRect(left, accentY, 120, 8)
  } else if (input.theme === 'LAVENDER') {
    ctx.beginPath()
    ctx.arc(center, accentY, 7, 0, Math.PI * 2)
    ctx.fill()
  } else {
    const accentWidth = input.theme === 'OCEAN' ? 72 : 96
    roundRect(ctx, center - accentWidth / 2, accentY - 4, accentWidth, 8, 4)
    ctx.fill()
  }

  const urlY = 1510
  const supporting = fitText(
    ctx,
    sanitizeStoryText(input.supportingText ?? DEFAULT_SUPPORTING_TEXT),
    contentWidth - 40,
    170,
    input.theme === 'SUNSET' ? 48 : 46,
    30,
    (size) => `${input.theme === 'SUNSET' ? 600 : 400} ${size}px ${SANS}`,
    1.35,
    3,
  )
  const supportingTop = accentY + (editorial ? 58 : 62)
  const supportingBottom = supportingTop + supporting.size + (supporting.lines.length - 1) * supporting.lineHeight
  if (supportingBottom <= urlY - 90) {
    ctx.font = `${input.theme === 'SUNSET' ? 600 : 400} ${supporting.size}px ${SANS}`
    ctx.fillStyle = input.theme === 'SUNSET' ? style.text : style.muted
    ctx.textAlign = editorial ? 'left' : 'center'
    supporting.lines.forEach((line, index) => {
      ctx.fillText(line, headlineX, supportingTop + supporting.size + index * supporting.lineHeight)
    })
  }

  // Herkese açık profil adresi. Altındaki boşluk Instagram bağlantı çıkartması içindir.
  const url = fitSingleLine(ctx, displayHost(input.profileUrl), contentWidth, 42, 18, (size) => `700 ${size}px ${SANS}`)
  ctx.font = `700 ${url.size}px ${SANS}`
  ctx.fillStyle = style.text
  ctx.textAlign = editorial ? 'left' : 'center'
  ctx.fillText(url.text, editorial ? left : center, urlY)

  return canvas
}

export interface ConversationStoryInput {
  username: string
  displayName: string
  profileUrl: string
  avatarUrl?: string | null
  theme: StoryTheme
  question: string
  answer: string
}

interface ConversationLine {
  section: 'question' | 'answer'
  text: string
}

interface ConversationSection {
  section: 'question' | 'answer'
  lines: string[]
  continued: boolean
}

const CONVERSATION_TOP = 650
const CONVERSATION_BOTTOM = 1460
const QUESTION_LABEL_HEIGHT = 64
const ANSWER_LABEL_HEIGHT = 76
const SECTION_GAP = 54
const CARD_PADDING_Y = 48

interface ConversationLineHeights {
  question: number
  answer: number
}

function lineHeights(value: number | ConversationLineHeights): ConversationLineHeights {
  return typeof value === 'number' ? { question: value, answer: value } : value
}

function sectionHeight(section: ConversationSection, heights: ConversationLineHeights) {
  const label = section.section === 'question' ? QUESTION_LABEL_HEIGHT : ANSWER_LABEL_HEIGHT
  const padding = section.section === 'question' ? CARD_PADDING_Y * 2 : 16
  return label + padding + Math.max(1, section.lines.length) * heights[section.section]
}

function pageHeight(sections: ConversationSection[], heights: ConversationLineHeights) {
  return sections.reduce((total, section, index) => total + sectionHeight(section, heights) + (index > 0 ? SECTION_GAP : 0), 0)
}

export function paginateConversationLines(
  questionLines: string[],
  answerLines: string[],
  lineHeight: number | ConversationLineHeights,
  availableHeight = CONVERSATION_BOTTOM - CONVERSATION_TOP,
): ConversationSection[][] {
  const heights = lineHeights(lineHeight)
  const lines: ConversationLine[] = [
    ...questionLines.map((text) => ({ section: 'question' as const, text })),
    ...answerLines.map((text) => ({ section: 'answer' as const, text })),
  ]
  const pages: ConversationSection[][] = []
  let current: ConversationSection[] = []
  const seen = new Set<ConversationLine['section']>()

  for (const line of lines) {
    const last = current[current.length - 1]
    const candidate: ConversationSection[] = current.map((section) => ({ ...section, lines: [...section.lines] }))
    if (last && last.section === line.section) {
      candidate[candidate.length - 1].lines.push(line.text)
    } else {
      candidate.push({ section: line.section, lines: [line.text], continued: seen.has(line.section) })
    }
    if (current.length > 0 && pageHeight(candidate, heights) > availableHeight) {
      pages.push(current)
      current = [{ section: line.section, lines: [line.text], continued: seen.has(line.section) }]
    } else {
      current = candidate
    }
    seen.add(line.section)
  }
  if (current.length > 0) pages.push(current)
  return pages.length > 0 ? pages : [[{ section: 'question', lines: [''], continued: false }]]
}

interface TextUnit {
  section: 'question' | 'answer'
  text: string
}

export function splitStorySentences(text: string): string[] {
  if (!text) return []
  if (typeof Intl !== 'undefined' && typeof Intl.Segmenter === 'function') {
    const segments = Array.from(new Intl.Segmenter('tr', { granularity: 'sentence' }).segment(text), (part) => part.segment)
    if (segments.join('') === text) return segments
  }
  const parts = text.match(/[^.!?…\n]+(?:[.!?…]+["”’')\]]*|\n+|$)\s*/g)
  return parts && parts.join('') === text ? parts : [text]
}

function splitWords(text: string): string[] {
  return text.match(/\S+\s*|\s+/g) ?? [text]
}

function splitGraphemeChunks(text: string, size: number): string[] {
  const parts = graphemes(text)
  const chunks: string[] = []
  for (let index = 0; index < parts.length; index += size) {
    chunks.push(parts.slice(index, index + size).join(''))
  }
  return chunks
}

export function paginateConversationText(
  question: string,
  answer: string,
  measureLines: (section: 'question' | 'answer', text: string) => number,
  lineHeight: number | ConversationLineHeights,
  availableHeight = CONVERSATION_BOTTOM - CONVERSATION_TOP,
): { pages: ConversationSection[][]; questionText: string[]; answerText: string[] } {
  const heights = lineHeights(lineHeight)
  const questionUnits = splitStorySentences(question)
  const answerUnits = splitStorySentences(answer)
  const units: TextUnit[] = [
    ...(questionUnits.length ? questionUnits : ['']).map((text) => ({ section: 'question' as const, text })),
    ...(answerUnits.length ? answerUnits : ['']).map((text) => ({ section: 'answer' as const, text })),
  ]

  const pages: ConversationSection[][] = []
  let current: ConversationSection[] = []
  const started = new Set<ConversationLine['section']>()
  const questionText: string[] = []
  const answerText: string[] = []

  const sectionLines = (section: ConversationSection) => measureLines(section.section, section.lines.join(''))

  const heightOf = (sections: ConversationSection[]) => sections.reduce((total, section, index) => {
    const label = section.section === 'question' ? QUESTION_LABEL_HEIGHT : ANSWER_LABEL_HEIGHT
    const padding = section.section === 'question' ? CARD_PADDING_Y * 2 : 16
    return total + label + padding + Math.max(1, sectionLines(section)) * heights[section.section] + (index > 0 ? SECTION_GAP : 0)
  }, 0)

  const withUnit = (sections: ConversationSection[], unit: TextUnit, continued: boolean): ConversationSection[] => {
    const next = sections.map((section) => ({ ...section, lines: [...section.lines] }))
    const last = next[next.length - 1]
    if (last && last.section === unit.section) {
      last.lines[0] += unit.text
    } else {
      next.push({ section: unit.section, lines: [unit.text], continued })
    }
    return next
  }

  const fitsAlone = (unit: TextUnit) => heightOf([{ section: unit.section, lines: [unit.text], continued: true }]) <= availableHeight

  const expanded: TextUnit[] = []
  for (const unit of units) {
    if (fitsAlone(unit)) {
      expanded.push(unit)
      continue
    }
    for (const word of splitWords(unit.text)) {
      const wordUnit = { section: unit.section, text: word }
      if (fitsAlone(wordUnit)) {
        expanded.push(wordUnit)
        continue
      }
      for (const chunk of splitGraphemeChunks(word, 12)) {
        expanded.push({ section: unit.section, text: chunk })
      }
    }
  }

  for (const unit of expanded) {
    const continued = started.has(unit.section)
    const candidate = withUnit(current, unit, continued)
    if (current.length > 0 && heightOf(candidate) > availableHeight) {
      pages.push(current)
      current = [{ section: unit.section, lines: [unit.text], continued }]
    } else {
      current = candidate
    }
    started.add(unit.section)
  }
  if (current.length > 0) pages.push(current)
  const result = pages.length > 0 ? pages : [[{ section: 'question' as const, lines: [''], continued: false }]]

  for (const page of result) {
    for (const section of page) {
      const text = section.lines.join('')
      if (section.section === 'question') questionText.push(text)
      else answerText.push(text)
    }
  }
  return { pages: result, questionText, answerText }
}

function conversationFontSizes(question: string, answer: string) {
  const length = graphemes(question).length + graphemes(answer).length
  if (length <= 120) return { question: 68, answer: 56 }
  if (length <= 320) return { question: 56, answer: 48 }
  if (length <= 700) return { question: 48, answer: 42 }
  return { question: 42, answer: 38 }
}

export async function renderConversationStoryImages(
  input: ConversationStoryInput,
  avatarOverride?: StoryAvatar,
): Promise<{ canvases: HTMLCanvasElement[]; question: string; answer: string }> {
  const [, avatar] = await Promise.all([
    loadFonts(),
    avatarOverride ? Promise.resolve(avatarOverride) : loadStoryAvatar(input.avatarUrl),
  ])
  const style = themes[input.theme] ?? themes.MIDNIGHT
  const question = sanitizeStoryText(input.question)
  const answer = sanitizeStoryText(input.answer)
  let sizes = conversationFontSizes(question, answer)
  const questionFamily = input.theme === 'SUNSET' || input.theme === 'OCEAN' ? SANS : SERIF

  const measureCanvas = document.createElement('canvas')
  const measure = measureCanvas.getContext('2d')
  if (!measure) throw new Error('Görsel oluşturulamadı')
  const textWidth = STORY_WIDTH - 110 * 2 - 72 * 2

  const layout = (current: { question: number; answer: number }) => {
    const heights = { question: current.question * 1.22, answer: current.answer * 1.3 }
    const measureLines = (section: 'question' | 'answer', text: string) => {
      if (section === 'question') measure.font = `700 ${current.question}px ${questionFamily}`
      else measure.font = `500 ${current.answer}px ${SANS}`
      return Math.max(1, wrapStoryText(measure, text || ' ', textWidth).length)
    }
    const pages = paginateConversationText(question || ' ', answer || ' ', measureLines, heights).pages.map((page) =>
      page.map((section) => {
        if (section.section === 'question') measure.font = `700 ${current.question}px ${questionFamily}`
        else measure.font = `500 ${current.answer}px ${SANS}`
        return { ...section, lines: wrapStoryText(measure, section.lines.join('') || ' ', textWidth) }
      }),
    )
    return { heights, pages }
  }

  let result = layout(sizes)
  while (result.pages.length > 1 && sizes.question > 38 && sizes.answer > 34) {
    sizes = {
      question: Math.max(38, sizes.question - 2),
      answer: Math.max(34, sizes.answer - 2),
    }
    result = layout(sizes)
  }
  measureCanvas.width = 0
  measureCanvas.height = 0
  const lineHeight = result.heights
  const pages = result.pages

  const canvases = pages.map((sections, pageIndex) => {
    const canvas = document.createElement('canvas')
    canvas.width = STORY_WIDTH
    canvas.height = STORY_HEIGHT
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('Görsel oluşturulamadı')
    ctx.textBaseline = 'alphabetic'
    style.background(ctx)

    const left = 110
    const contentWidth = STORY_WIDTH - left * 2
    const center = STORY_WIDTH / 2
    const editorial = input.theme === 'MINIMAL'

    ctx.textAlign = 'center'
    ctx.fillStyle = style.muted
    ctx.font = `700 40px ${SERIF}`
    ctx.fillText('ask', center, 300)

    drawAvatar(ctx, style, avatar, input.displayName || input.username, center, 430, 78)
    const username = fitSingleLine(ctx, `@${input.username}`, contentWidth, 46, 22, (size) => `700 ${size}px ${SANS}`)
    ctx.font = `700 ${username.size}px ${SANS}`
    ctx.fillStyle = style.text
    ctx.textAlign = 'center'
    ctx.fillText(username.text, center, 580)

    const used = pageHeight(sections, lineHeight)
    const yStart = CONVERSATION_TOP + Math.max(0, (CONVERSATION_BOTTOM - CONVERSATION_TOP - used) / 2)
    let y = yStart

    for (const section of sections) {
      const height = sectionHeight(section, lineHeight)
      if (section.section === 'question') {
        ctx.save()
        if (!editorial) {
          ctx.shadowColor = 'rgba(0,0,0,0.14)'
          ctx.shadowBlur = 40
          ctx.shadowOffsetY = 14
        }
        ctx.fillStyle = style.card
        roundRect(ctx, left, y, contentWidth, height, style.cardRadius)
        ctx.fill()
        ctx.restore()
        if (editorial) {
          ctx.strokeStyle = '#111111'
          ctx.lineWidth = 3
          roundRect(ctx, left, y, contentWidth, height, style.cardRadius)
          ctx.stroke()
        }
        const textX = left + 72
        ctx.textAlign = 'left'
        ctx.fillStyle = style.cardMuted
        ctx.font = `700 30px ${SANS}`
        ctx.fillText(section.continued ? 'Anonim sordu · devam' : 'Anonim sordu', textX, y + CARD_PADDING_Y + 30)
        ctx.fillStyle = style.cardText
        ctx.font = `700 ${sizes.question}px ${questionFamily}`
        const textTop = y + CARD_PADDING_Y + QUESTION_LABEL_HEIGHT
        section.lines.forEach((line, index) => {
          ctx.fillText(line, textX, textTop + sizes.question * 0.85 + index * lineHeight.question)
        })
      } else {
        const textX = left + 72
        ctx.fillStyle = style.accent
        roundRect(ctx, left + 18, y + 8, 8, height - 16, 4)
        ctx.fill()
        ctx.textAlign = 'left'
        ctx.fillStyle = input.theme === 'SUNSET' ? style.text : style.muted
        const label = fitSingleLine(
          ctx,
          `@${input.username} cevapladı${section.continued ? ' · devam' : ''}`,
          contentWidth - 110,
          32,
          20,
          (size) => `700 ${size}px ${SANS}`,
        )
        ctx.font = `700 ${label.size}px ${SANS}`
        ctx.fillText(label.text, textX, y + 42)
        ctx.fillStyle = style.text
        ctx.font = `500 ${sizes.answer}px ${SANS}`
        const textTop = y + ANSWER_LABEL_HEIGHT
        section.lines.forEach((line, index) => {
          ctx.fillText(line, textX, textTop + sizes.answer * 0.85 + index * lineHeight.answer)
        })
      }
      y += height + SECTION_GAP
    }

    const url = fitSingleLine(ctx, displayHost(input.profileUrl), contentWidth, 40, 18, (size) => `700 ${size}px ${SANS}`)
    ctx.font = `700 ${url.size}px ${SANS}`
    ctx.fillStyle = style.text
    ctx.textAlign = 'center'
    ctx.fillText(url.text, center, 1530)

    if (pages.length > 1) {
      ctx.font = `600 30px ${SANS}`
      ctx.fillStyle = style.muted
      ctx.fillText(`${pageIndex + 1} / ${pages.length}`, center, 1600)
    }
    return canvas
  })

  return { canvases, question, answer }
}

export function storyCanvasToBlob(canvas: HTMLCanvasElement): Promise<Blob> {
  return new Promise((resolve, reject) => {
    try {
      canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('Görsel oluşturulamadı'))), 'image/png')
    } catch (error) {
      reject(error)
    }
  })
}
