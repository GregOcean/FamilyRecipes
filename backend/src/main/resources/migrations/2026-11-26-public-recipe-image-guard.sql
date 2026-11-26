-- Public recipes must have at least one owned image. No placeholder is generated.
-- Existing public recipes with no cover, gallery image, or step image are made private;
-- their owner can add an image and publish again.
UPDATE recipe r
SET r.visibility='private', r.shared_group_ids='[]'
WHERE r.visibility='public'
  AND COALESCE(r.cover_image,'')=''
  AND NOT EXISTS (
    SELECT 1 FROM recipe_image i
    WHERE i.recipe_id=r.id AND COALESCE(i.url,'')<>''
  )
  AND NOT EXISTS (
    SELECT 1 FROM cooking_step s
    WHERE s.recipe_id=r.id AND COALESCE(s.image,'')<>''
  );
