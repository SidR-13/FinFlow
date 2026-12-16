/** Whether a refused request means the signed-in session is over. */
export function endsSession(status: number | undefined, url: string | undefined): boolean {
  // Under /api/auth/ a 401 means the password was wrong, not that a session ended.
  return status === 401 && !url?.startsWith('/api/auth/')
}
