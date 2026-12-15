import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { ApiClient } from '@/api/api-client'
import { createQueryClient } from '@/api/queries'
import { App } from '@/app/app'
import { Session } from '@/features/session/session'
import './index.css'

const queryClient = createQueryClient()
const session = new Session({ apiClient: new ApiClient(), queryClient })
void session.load()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App session={session} queryClient={queryClient} />
  </StrictMode>,
)
