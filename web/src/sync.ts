export type Failure = {status:number;retry:number}
export type Job = (signal:AbortSignal)=>Promise<Failure|undefined>
export const interval=180_000
export function delay(error?:Failure) {
  if (error && [400,401,403,404,503].includes(error.status)) return 0
  return Math.max(interval,(error?.retry || 0)*1000)
}

// One foreground tab owns this sequence. A stop lets the current request finish.
export async function runQueue(jobs:Job[],signal:AbortSignal,progress:(n:number)=>void) {
  for (const [i,job] of jobs.entries()) {
    if (signal.aborted) return
    const failure=await job(signal)
    if (signal.aborted) return
    if (failure && [401,403,429,503].includes(failure.status)) return failure
    progress(i+1)
  }
}
