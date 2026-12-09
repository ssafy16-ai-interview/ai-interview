class InterviewPcm extends AudioWorkletProcessor {
  constructor() {
    super()
    this.active = false
    this.samples = 0
    this.reset()
    this.port.onmessage = ({ data }) => {
      if (data === 'start') this.active = true
      if (data === 'flush') {
        this.active = false
        this.send()
        this.port.postMessage({ type: 'flushed' })
      }
    }
  }

  reset() {
    this.buffer = new DataView(new ArrayBuffer(32000))
    this.size = 0
  }

  send() {
    if (!this.size) return
    const pcm = this.buffer.buffer.slice(0, this.size * 2)
    this.port.postMessage({ type: 'pcm', pcm, captureMs: Math.floor(this.samples / 16) }, [pcm])
    this.samples += this.size
    this.reset()
  }

  process(inputs) {
    const mono = inputs[0]?.[0]
    if (!this.active || !mono) return true
    for (const sample of mono) {
      const value = Math.max(-1, Math.min(1, sample))
      this.buffer.setInt16(this.size * 2, value * (value < 0 ? 32768 : 32767), true)
      if (++this.size === 16000) this.send()
    }
    return true
  }
}

registerProcessor('interview-pcm', InterviewPcm)
