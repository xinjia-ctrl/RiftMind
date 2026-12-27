package riftmind;

import riftmind.ReviewJobs.*;

interface ReviewQueue extends AutoCloseable {
    Page submit(Submit request,long deadlineMs);
    Page read(Cursor cursor,boolean cancel);
    String mode();
    @Override void close();
}
