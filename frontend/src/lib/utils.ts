import { clsx, type ClassValue } from 'clsx'
import { twMerge } from 'tailwind-merge'

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}

export function formatRelative(value: string | Date) {
  const date = typeof value === 'string' ? new Date(value) : value
  const diff = Date.now() - date.getTime()
  const minutes = Math.floor(diff / 60000)
  if (minutes < 1) return 'az önce'
  if (minutes < 60) return `${minutes} dk önce`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours} sa önce`
  const days = Math.floor(hours / 24)
  if (days < 7) return `${days} gün önce`
  const sameYear = date.getFullYear() === new Date().getFullYear()
  const year = sameYear ? undefined : 'numeric'
  return new Intl.DateTimeFormat('tr-TR', { day: 'numeric', month: 'short', year }).format(date)
}

export function initials(name: string) {
  const parts = name.trim().split(/\s+/).filter(Boolean)
  if (parts.length === 0) return '?'
  const first = Array.from(parts[0])[0] ?? '?'
  const second = parts.length > 1 ? Array.from(parts[parts.length - 1])[0] : ''
  return (first + second).toLocaleUpperCase('tr-TR')
}

export async function copyText(text: string) {
  if (navigator.clipboard && window.isSecureContext) {
    await navigator.clipboard.writeText(text)
    return
  }
  const area = document.createElement('textarea')
  area.value = text
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.opacity = '0'
  document.body.appendChild(area)
  area.select()
  const ok = document.execCommand('copy')
  document.body.removeChild(area)
  if (!ok) throw new Error('Kopyalanamadı')
}

export function isInAppBrowser(userAgent = navigator.userAgent) {
  return /Instagram|FBAN|FBAV|FB_IAB|Threads|Twitter|Line\/|TikTok|musical_ly|Snapchat|LinkedInApp|Barcelona/i.test(userAgent)
}

export function displayHost(url: string) {
  return url.replace(/^https?:\/\//, '').replace(/\/$/, '')
}
