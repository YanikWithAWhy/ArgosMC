-- Anticheat flags are readable with the cases again, so flags.view, which V25 handed out, goes away. Panoptes keeps
-- panoptes.view.
UPDATE staff_roles SET permissions = array_remove(permissions, 'flags.view') WHERE 'flags.view' = ANY (permissions);
