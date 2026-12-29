package riftmind;

/** Process totals across planning, reviews, questions and drafts. Never retain request text. */
final class CloudUsage {
    record Totals(long calls,long failures,long unreported,long input,long output,long cacheHit,
                  long cacheMiss,long unclassified) {}
    private long calls,failures,unreported,input,output,cacheHit,cacheMiss,unclassified;

    synchronized void record(boolean success,int prompt,int completion,int cached) {
        calls++;
        if (!success) failures++;
        if (prompt<0 || completion<0) {
            unreported++;
            return;
        }
        input+=prompt;
        output+=completion;
        if (cached>=0 && cached<=prompt) {
            cacheHit+=cached;
            cacheMiss+=prompt-cached;
        } else unclassified+=prompt;
    }

    synchronized Totals totals() {
        return new Totals(calls,failures,unreported,input,output,cacheHit,cacheMiss,unclassified);
    }
}
