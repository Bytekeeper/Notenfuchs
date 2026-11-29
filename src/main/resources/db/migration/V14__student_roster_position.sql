-- The class's student order, set by dragging on the class page. NULL until the first reorder:
-- those students sort after the ordered ones by id, which is the order they were entered in.
ALTER TABLE student ADD COLUMN roster_position INTEGER;
