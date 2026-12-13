// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it } from 'vitest'
import { LaterZone } from './cardParts.tsx'

afterEach(cleanup)

it.each([
  { configured: true, url: 'http://jellyfin.home.lan:8096' },
  { configured: false, url: null },
])('gives nothing in the Coming later zone a Tab stop (configured: $configured)', ({ configured, url }) => {
  render(<LaterZone kind="jellyfin" configured={configured} url={url} />)
  fireEvent.click(screen.getByText('Preview sync and libraries'))
  const zone = screen.getByRole('group', { name: 'Coming later' })

  // jsdom has no tab order, so this checks what decides one: anything that accepts focus has a negative tabIndex.
  const tabStops = Array.from(zone.querySelectorAll<HTMLElement>('*')).filter((element) => {
    element.focus()
    return document.activeElement === element && element.tabIndex >= 0
  })

  expect(tabStops).toEqual([])
  expect(screen.getByRole('switch', { name: 'Sync' }).getAttribute('aria-disabled')).toBe('true')
})
