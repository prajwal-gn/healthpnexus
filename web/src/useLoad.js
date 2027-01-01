import { useEffect, useState } from 'react';
import { api } from './auth.js';

/**
 * Loads one address. While the same address reloads, what is on screen stays, so typed text is not lost.
 * A refusal or failure replaces it. Answers that arrive after the screen has moved on are ignored.
 */
export function useLoad(path, version = 0) {
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    // no address means there is nothing this user may load
    if (!path) {
      setState({ path, data: [] });
      return undefined;
    }
    let current = true;
    setState((last) => (last.path === path && last.data !== undefined
      ? { ...last, loading: true }
      : { path, loading: true }));
    api(path)
      .then((data) => current && setState({ path, data }))
      .catch((error) => current && setState({ path, error }));
    return () => { current = false; };
  }, [path, version]);
  return state;
}
