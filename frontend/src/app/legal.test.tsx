import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import { Providers } from './Providers'
import { routes } from './routes'

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <Providers>
      <RouterProvider router={router} />
    </Providers>,
  )
  return router
}

describe('privacy notice and terms of use', () => {
  it('are public pages with real text, no sign-in needed', async () => {
    renderAt('/privacy')
    expect(await screen.findByRole('heading', { level: 1, name: 'Privacy notice' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'What we keep' })).toBeInTheDocument()
    expect(screen.getByText(/Today nothing is deleted automatically/)).toBeInTheDocument()
  })

  it('the terms say the person uploading is responsible for the files', async () => {
    renderAt('/terms')
    expect(await screen.findByRole('heading', { level: 1, name: 'Terms of use' })).toBeInTheDocument()
    expect(screen.getByText(/Upload only files you are allowed to use/)).toBeInTheDocument()
  })

  it('follow the page language', async () => {
    renderAt('/privacy')
    await userEvent.click(await screen.findByRole('button', { name: 'Switch language to Arabic' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'إشعار الخصوصية' })).toBeInTheDocument()
    window.localStorage.removeItem('split.language')
  })

  it('are linked from the footer on every page', async () => {
    renderAt('/')
    const footer = await screen.findByRole('contentinfo')
    expect(within(footer).getByRole('link', { name: 'Privacy' })).toHaveAttribute('href', '/privacy')
    expect(within(footer).getByRole('link', { name: 'Terms' })).toHaveAttribute('href', '/terms')
  })

  it('are linked from the register checkbox and open in a new tab, so the form is not lost', async () => {
    renderAt('/register')
    await userEvent.type(await screen.findByLabelText('E-mail'), 'new@b.com')
    await userEvent.type(screen.getByLabelText('Password'), 'A-long-enough-pass-1')
    await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
    const terms = await screen.findByRole('link', { name: 'terms of use' })
    expect(terms).toHaveAttribute('href', '/terms')
    expect(terms).toHaveAttribute('target', '_blank')
    expect(screen.getByRole('link', { name: 'privacy notice' })).toHaveAttribute('href', '/privacy')
  })
})
