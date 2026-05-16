docker compose down
docker volume rm text-index_esdata text-index_pgdata
docker compose up -d

Verify after start:

# Should be empty (0 docs) on a fresh index
Invoke-RestMethod http://localhost:9200/texts/_count
# These three should all show "type":"keyword"
(Invoke-RestMethod http://localhost:9200/texts/_mapping).texts.mappings.properties.sourceType
(Invoke-RestMethod http://localhost:9200/texts/_mapping).texts.mappings.properties.contentType
(Invoke-RestMethod http://localhost:9200/texts/_mapping).texts.mappings.properties.programmingLanguage
