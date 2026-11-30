// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { LaterZone } from './cardParts.tsx'

afterEach(cleanup)

it.each([
  { configured: true, url: 'http://jellyfin.home.lan:8096' },
  { configured: false, url: null },
])('lets nothing in the Coming later zone take focus (configured: $configured)', ({ configured, url }) => {
  render(<LaterZone kind="jellyfin" configured={configured} url={url} />)
  const zone = screen.getByRole('group', { name: 'Coming later' })

  for (const element of Array.from(zone.querySelectorAll<HTMLElement>('*'))) element.focus()

  expect(document.activeElement).toBe(document.body)
  expect(screen.getByRole('switch', { name: 'Sync' }).getAttribute('aria-disabled')).toBe('true')
})
