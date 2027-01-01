import test from 'node:test'
import assert from 'node:assert/strict'
import { validate } from './init.mjs'

test('valid bilingual names',()=>validate('ir.example.notes','My Notes','My Notes'))
test('invalid IDs and unsafe names',()=>{
  for (const id of ['','com','a.class','a..b','a.b.debug','../../app','Dev.App','dev.starter.app'])
    assert.throws(()=>validate(id,'Test','Test'))
  assert.throws(()=>validate('ir.example.notes','</string>','App'))
})
