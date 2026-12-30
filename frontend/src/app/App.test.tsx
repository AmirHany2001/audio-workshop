import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import { Providers } from './Providers'
import { routes } from './routes'

function renderAt(path: string) {
  render(
    <Providers>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: [path] })} />
    </Providers>,
  )
}

describe('the home page', () => {
  it('shows the brand once, the headline and what the site does', () => {
    renderAt('/')
    expect(screen.getByRole('heading', { level: 1, name: 'SPLIT' })).toBeInTheDocument()
    expect(screen.getByText(/Take any song apart/)).toBeInTheDocument()
    expect(screen.getByRole('img', { name: /A song separating into vocals/ })).toBeInTheDocument()
    for (const feature of ['Split into parts', 'Edit', 'Mix and merge', 'Voiceover']) {
      expect(screen.getByRole('heading', { level: 3, name: feature })).toBeInTheDocument()
    }
  })

  it('the main buttons lead a visitor to the register page', () => {
    renderAt('/')
    for (const link of screen.getAllByRole('link', { name: 'Get started' })) {
      expect(link).toHaveAttribute('href', '/register')
    }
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
    expect(screen.getByText(/فكّك أي أغنية/)).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 3, name: 'التعديل' })).toBeInTheDocument()
    // the brand stays Latin and left to right
    expect(screen.getByRole('heading', { level: 1 })).toHaveAttribute('dir', 'ltr')
  })

  it('switches back to English', async () => {
    renderAt('/')
    await userEvent.click(screen.getByRole('button', { name: 'Switch language to Arabic' }))
    await userEvent.click(screen.getByRole('button', { name: 'تغيير اللغة إلى الإنجليزية' }))

    expect(document.documentElement.dir).toBe('ltr')
    expect(screen.getByText(/Take any song apart/)).toBeInTheDocument()
  })
})

describe('the other routes', () => {
  it('an unknown address shows page not found with a way back', () => {
    renderAt('/nope/nothing')
    const main = screen.getByRole('main')
    expect(within(main).getByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
    expect(within(main).getByRole('link', { name: 'Back to the home page' })).toHaveAttribute('href', '/')
  })
})
