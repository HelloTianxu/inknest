-- Remove obsolete experiment. Native settings chrome requires KPPMainApp running.
-- TSB was not a valid fix; never reinstate it during bulk deployment.
DELETE FROM properties
 WHERE handlerId='com.lab126.booklet.settings' AND name='default-chrome-style';
