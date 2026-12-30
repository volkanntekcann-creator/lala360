import { readFile } from "node:fs/promises";
const dataset=JSON.parse(await readFile(new URL("./open_set_dataset.tr.json",import.meta.url),"utf8"));
const fail=message=>{console.error("FAIL:",message);process.exitCode=1;};
const ids=dataset.cases?.map(item=>item.id)??[];
if(dataset.language!=="tr") fail("language must be tr");
if(!Number.isInteger(dataset.version)||dataset.version<1) fail("version must be positive integer");
if(!Array.isArray(dataset.cases)||dataset.cases.length<20) fail("at least 20 synthetic no-match cases required");
if(new Set(ids).size!==ids.length) fail("case IDs must be unique");
for(const item of dataset.cases??[]){
 if(!item.id||typeof item.query!=="string"||!item.query.trim()) fail("invalid query case");
 if(item.must_abstain!==true||!Array.isArray(item.relevant_memory_ids)||item.relevant_memory_ids.length!==0) fail(item.id+" must be a no-match abstention case");
 if(!Array.isArray(item.candidate_memory_ids)||!item.candidate_memory_ids.length||new Set(item.candidate_memory_ids).size!==item.candidate_memory_ids.length) fail(item.id+" needs unique candidate IDs");
 if(typeof item.category!=="string"||!item.category) fail(item.id+" needs category");
}
const categories=[...new Set((dataset.cases??[]).map(item=>item.category))];
if(categories.length<4) fail("at least four open-set categories required");
if(!process.exitCode) console.log(JSON.stringify({valid:true,version:dataset.version,cases:dataset.cases.length,categories},null,2));
