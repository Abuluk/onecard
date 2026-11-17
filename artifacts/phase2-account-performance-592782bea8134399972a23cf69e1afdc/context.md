# 2500 VU account-load diagnostic

The 30-minute run used 3,200 scheduled business requests per minute, with both
preallocated and maximum VUs set to 2,500. It completed 83,909 iterations but
did not meet the HTTP checks: 44.0032% of requests failed, 11,116 iterations
were dropped, 975 were interrupted, and p95/p99 latency reached about 60 s.
These timeouts do not establish that their transactions rolled back.

The run used the Java 25 `onecard-dev-account-pool20-phase2` container, with
the same 20-connection Hikari pool as the previously successful 1,500 VU
baseline. Of 94 resource samples, 33 included Hikari metrics. Those samples
showed 20 active connections, up to 179 pending requests, and no reported
connection timeouts; the latest observed pending count was 89. Sparse sampling
does not establish the cause of the HTTP timeouts or database wait time.

The database snapshot moved from 765,030 to 848,553 operations. It recorded
zero balance mismatches, zero unbalanced journals, and zero events in manual
review. The immediate post-run snapshot had 58,456 outbox events pending. The
queue later drained to zero before new fixtures were seeded. Timed-out and
interrupted requests may still have committed.

The main diagnostic difference from the successful full run is the VU limit
(2,500 versus 1,500); the arrival-rate target remained 3,200/minute. The
evidence supports keeping the 1,500 VU setup for the next acceptance repeat,
but it does not isolate the root cause of the 2,500 VU failure. The shared
development server continues to use its existing single disk.
