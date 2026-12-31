import { useEffect, useState } from 'react';
import { api } from './auth.js';

/** Loads one address. Answers that arrive after the screen has moved on are ignored. */
export function useLoad(path, version = 0) {
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let current = true;
    setState({ loading: true });
    api(path)
      .then((data) => current && setState({ data }))
      .catch((error) => current && setState({ error }));
    return () => { current = false; };
  }, [path, version]);
  return state;
}
