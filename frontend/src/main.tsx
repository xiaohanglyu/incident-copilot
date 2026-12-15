import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiClient } from '@/api/api-client'
import { createQueryClient } from '@/api/queries'
import { App } from '@/app/app'
import './index.css'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App apiClient={new ApiClient()} queryClient={createQueryClient()} />
  </StrictMode>,
)
