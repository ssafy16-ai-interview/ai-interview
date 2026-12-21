// The refresh cookie is HttpOnly, so the page cannot tell whether a server session may exist.
// This flag only records that this browser signed out or had its refresh rejected, so a signed-out
// visitor does not send a refresh request that fails on every page load. It holds no token and
// grants nothing: a missing or unreadable flag falls back to asking the server.
const signedOutKey = 'interview-auth-signed-out'

type FlagStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

function browserStorage(): FlagStorage | undefined {
  try {
    return window.localStorage
  } catch {
    return undefined
  }
}

export function rememberSignedOut(signedOut: boolean, storage = browserStorage()) {
  try {
    if (signedOut) storage?.setItem(signedOutKey, '1')
    else storage?.removeItem(signedOutKey)
  } catch {
    // Without storage the app keeps asking the server, which is the previous behavior.
  }
}

export function knownSignedOut(storage = browserStorage()) {
  try {
    return storage?.getItem(signedOutKey) === '1'
  } catch {
    return false
  }
}
