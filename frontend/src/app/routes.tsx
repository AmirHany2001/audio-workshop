import type { RouteObject } from 'react-router'
import { LandingPage } from '../features/landing/LandingPage'
import { Layout } from './Layout'
import { ComingNext, NotFound } from './Pages'

/** The route table is a plain list so a test can mount it in a memory router. */
export const routes: RouteObject[] = [
  {
    element: <Layout />,
    children: [
      { index: true, element: <LandingPage /> },
      { path: 'login', element: <ComingNext /> },
      { path: 'register', element: <ComingNext /> },
      { path: '*', element: <NotFound /> },
    ],
  },
]
