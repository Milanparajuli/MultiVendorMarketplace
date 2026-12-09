type Listener = () => void;
const listeners = new Set<Listener>();

/** Raised when the API says the session is over (401 after the server's own refresh attempt). */
export const sessionEvents = {
  onExpired(listener: Listener): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },
  expired(): void {
    listeners.forEach((listener) => listener());
  },
};
