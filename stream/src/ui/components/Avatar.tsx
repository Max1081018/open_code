import { useEffect, useState } from 'preact/hooks';
import { Icon } from './Icon';
import { currentUser, onUser } from '../../core/sync/account';
import type { AccountUser } from '../../core/sync/supabase';

export function useUser(): AccountUser | null {
  const [u, setU] = useState(currentUser());
  useEffect(() => onUser(setU), []);
  return u;
}

export function Avatar({ size = 32 }: { size?: number }) {
  const u = useUser();
  const [broken, setBroken] = useState(false);
  if (u?.avatar && !broken)
    return <img class="avatar-img" src={u.avatar} alt="" width={size} height={size} referrerpolicy="no-referrer" onError={() => setBroken(true)} />;
  if (u) return <span class="avatar-fallback" style={{ width: size, height: size }}>{(u.name || u.email || '?')[0].toUpperCase()}</span>;
  return <Icon name="user" />;
}
