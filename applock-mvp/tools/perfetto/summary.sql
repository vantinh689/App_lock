CREATE PERFETTO VIEW app AS SELECT s.*, t.name thread_name, t.is_main_thread, t.utid FROM slice s JOIN thread_track tt ON s.track_id=tt.id JOIN thread t USING(utid) JOIN process p USING(upid) WHERE p.name='com.kidguard.app' AND s.dur>0;
CREATE PERFETTO VIEW frames AS SELECT * FROM app WHERE is_main_thread AND name GLOB 'Choreographer#doFrame*';
SELECT round((ts-trace_start())/1e9,1) start, round(dur/1e6,1) ms, name FROM frames ORDER BY dur DESC LIMIT 10;
SELECT CAST((ts-trace_start())/1e9 AS INT) sec,count(*) n, sum(dur>16666667) slow,round(avg(dur)/1e6,1) avg_ms,round(max(dur)/1e6,1) worst_ms FROM frames GROUP BY 1;
SELECT jank_type,count(*) n,round(avg(dur)/1e6,2) avg_ms FROM actual_frame_timeline_slice JOIN process USING(upid) WHERE process.name='com.kidguard.app' GROUP BY 1;
SELECT substr(name,1,32) label,count(*) n,round(sum(dur)/1e6,1) total_ms,round(max(dur)/1e6,1) worst_ms FROM app WHERE is_main_thread GROUP BY 1 ORDER BY 3 DESC LIMIT 30;
SELECT state,round(sum(min(f.ts+f.dur,t.ts+t.dur)-max(f.ts,t.ts))/1e6,1) ms FROM frames f JOIN thread_state t ON f.utid=t.utid AND t.ts<f.ts+f.dur AND f.ts<t.ts+t.dur WHERE f.dur>16666667 GROUP BY 1;
