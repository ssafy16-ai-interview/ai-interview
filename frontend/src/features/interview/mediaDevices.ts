import { onScopeDispose, ref } from 'vue'

export interface DeviceOption { id: string; label: string }
type DeviceInfo = Pick<MediaDeviceInfo, 'deviceId' | 'kind' | 'label'>

// 권한을 받기 전에는 deviceId와 이름이 비어 있으므로 고를 수 있는 장치만 남기고, 이름이 없으면 번호를 붙인다.
export function deviceOptions(list: readonly DeviceInfo[], kind: 'videoinput' | 'audioinput'): DeviceOption[] {
  const fallback = kind === 'videoinput' ? '카메라' : '마이크'
  return list
    .filter(device => device.kind === kind && device.deviceId)
    .map((device, index) => ({ id: device.deviceId, label: device.label || `${fallback} ${index + 1}` }))
}

// 연결된 카메라·마이크 목록. 장치를 꽂거나 뽑으면(devicechange) 다시 읽는다.
export function useDeviceList() {
  const cameras = ref<DeviceOption[]>([])
  const microphones = ref<DeviceOption[]>([])
  const mediaDevices = globalThis.navigator?.mediaDevices
  let request = 0

  async function refresh() {
    if (!mediaDevices?.enumerateDevices) return
    const current = ++request
    try {
      const list = await mediaDevices.enumerateDevices()
      if (current !== request) return
      cameras.value = deviceOptions(list, 'videoinput')
      microphones.value = deviceOptions(list, 'audioinput')
    } catch {
      // 목록을 못 읽어도 브라우저 기본 장치로는 점검할 수 있으므로 선택 칸만 숨긴다.
      if (current === request) cameras.value = microphones.value = []
    }
  }

  mediaDevices?.addEventListener?.('devicechange', refresh)
  onScopeDispose(() => mediaDevices?.removeEventListener?.('devicechange', refresh))
  return { cameras, microphones, refresh }
}

// 지금 열려 있는 장치의 deviceId. 선택 칸이 실제로 쓰는 장치를 보이게 한다.
export function activeDeviceId(stream: MediaStream | null) {
  const track = stream?.getTracks()[0]
  return track?.getSettings?.().deviceId ?? ''
}
