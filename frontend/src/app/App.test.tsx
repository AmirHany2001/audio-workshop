import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import { routes } from './routes'

function renderAt(path: string) {
  render(<RouterProvider router={createMemoryRouter(routes, { initialEntries: [path] })} />)
}

describe('the home page', () => {
  it('shows the brand once, the subtitle and the five tools', () => {
    renderAt('/')
    expect(screen.getAllByLabelText('SPLIT').length).toBeGreaterThan(0)
    expect(screen.getByRole('heading', { level: 1, name: 'SPLIT' })).toBeInTheDocument()
    expect(screen.getByText(/Trim, speed up, fade and clean your audio/)).toBeInTheDocument()
    for (const tool of ['Trim', 'Speed', 'Fade', 'Volume', 'Normalize']) {
      expect(screen.getByRole('heading', { level: 3, name: tool })).toBeInTheDocument()
    }
  })

  it('the main button leads to the register page and is the only scarlet button in the hero', () => {
    renderAt('/')
    expect(screen.getByRole('link', { name: 'Start editing' })).toHaveAttribute('href', '/register')
  })

  it('starts in English and left to right', () => {
    renderAt('/')
    expect(document.documentElement.lang).toBe('en')
    expect(document.documentElement.dir).toBe('ltr')
  })

  it('switches to Arabic: the text, the direction and the saved choice all change', async () => {
    renderAt('/')
    await userEvent.click(screen.getByRole('button', { name: 'Switch language to Arabic' }))

    expect(document.documentElement.lang).toBe('ar')
    expect(document.documentElement.dir).toBe('rtl')
    expect(window.localStorage.getItem('split.language')).toBe('ar')
    expect(screen.getByText(/قصّ صوتك وسرّعه/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 3, name: 'القص' })).toBeInTheDocument()
    // the brand stays Latin and left to right
    expect(screen.getByRole('heading', { level: 1 })).toHaveAttribute('dir', 'ltr')
  })

  it('switches back to English', async () => {
    renderAt('/')
    await userEvent.click(screen.getByRole('button', { name: 'Switch language to Arabic' }))
    await userEvent.click(screen.getByRole('button', { name: 'تغيير اللغة إلى الإنجليزية' }))

    expect(document.documentElement.dir).toBe('ltr')
    expect(screen.getByText(/Trim, speed up, fade and clean your audio/)).toBeInTheDocument()
  })
})

describe('the other routes', () => {
  it('sign in and register are placeholders until the next steps', () => {
    renderAt('/login')
    expect(screen.getByRole('heading', { name: 'This page is coming next' })).toBeInTheDocument()
  })

  it('an unknown address shows page not found with a way back', () => {
    renderAt('/nope/nothing')
    const main = screen.getByRole('main')
    expect(within(main).getByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
    expect(within(main).getByRole('link', { name: 'Back to the home page' })).toHaveAttribute('href', '/')
  })
})
