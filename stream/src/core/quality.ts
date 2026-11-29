/** The quality profile in force right now: user setting + live network picture. */
import { resolveProfile, type ProfileParams } from './playback/profiles';
import { networkMonitor } from './net/monitor';
import { settings } from './store/state';

export function activeProfile(): ProfileParams {
  return resolveProfile(settings.get().qualityProfile, networkMonitor.snapshot());
}
