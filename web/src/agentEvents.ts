// The review endpoint emits one JSON line per SSE frame.
export async function* agentEvents(stream:ReadableStream<Uint8Array>) {
  const reader=stream.getReader()
  const decoder=new TextDecoder()
  let buffer=''
  try {
    while(true){
      const {value,done}=await reader.read()
      if(done) throw Error('报告未结束')
      buffer+=decoder.decode(value,{stream:true})
      let end
      while((end=buffer.indexOf('\n\n'))>=0){
        const [event,line]=buffer.slice(0,end).split('\n')
        buffer=buffer.slice(end+2)
        if(!event.startsWith('event: ') || !line?.startsWith('data: ')) throw Error('响应格式异常')
        const type=event.slice(7)
        yield {type,data:JSON.parse(line.slice(6))}
        if(type==='done'||type==='error') return
      }
    }
  } finally {
    reader.releaseLock()
  }
}
