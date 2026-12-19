import { Toaster as Sonner, type ToasterProps } from 'sonner'

function Toaster(props: ToasterProps) {
  return <Sonner position="top-center" closeButton richColors {...props} />
}

export { Toaster }
