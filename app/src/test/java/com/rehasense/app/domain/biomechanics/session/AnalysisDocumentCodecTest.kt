package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.data.biomechanics.CameraBiomechanicsProcessor
import com.rehasense.app.domain.pose.*
import org.junit.Test

class AnalysisDocumentCodecTest {
    private fun payload(): Map<String, Any?> {
        val worker = CameraBiomechanicsProcessor()
        val points = listOf(23 to (.25f to .2f),25 to (.25f to .5f),27 to (.35f to .7f),
            11 to (.25f to .1f),31 to (.4f to .7f),24 to (.65f to .2f),26 to (.65f to .5f),
            28 to (.75f to .7f),12 to (.65f to .1f),32 to (.8f to .7f)).map { (id,xy) ->
            PoseLandmark(BodyLandmark.fromId(id)!!,NormalizedPosition(xy.first,xy.second,null),null,.9f,.9f)
        }
        worker.process(PoseFrame(0,1000,1000,points)); worker.process(PoseFrame(100,1000,1000,points))
        return worker.finishSummary()!!.toStorageFields()
    }
    @Test fun splitAndJoinRealSummaryPreservesAllFields() {
        val data=payload(); val id=data.getValue("analysisId") as String
        val encoded=AnalysisDocumentCodec.encode(data,id)
        check(encoded.parts.keys==setOf("HIP","KNEE","ANKLE"))
        check("joints" !in encoded.header && "bilateral" !in encoded.header)
        check(AnalysisStoragePolicy.samePayload(data,AnalysisDocumentCodec.decode(encoded.header,encoded.parts,id)))
    }
    @Test fun missingOrExtraPartIsRejected() {
        val data=payload(); val id=data.getValue("analysisId") as String; val e=AnalysisDocumentCodec.encode(data,id)
        check(AnalysisDocumentCodec.decode(e.header,e.parts-"ANKLE",id)==null)
        check(AnalysisDocumentCodec.decode(e.header,e.parts+("OTHER" to emptyMap<String,Any?>()),id)==null)
    }
    @Test fun swappedPartsAndIncorrectDocumentIdentityAreRejected() {
        val data=payload(); val id=data.getValue("analysisId") as String; val e=AnalysisDocumentCodec.encode(data,id)
        check(AnalysisDocumentCodec.decode(e.header,e.parts+mapOf("KNEE" to e.parts.getValue("HIP")),id)==null)
        check(AnalysisDocumentCodec.decode(e.header,e.parts,"12345678-1234-1234-1234-123456789abc")==null)
    }
    @Test fun rawFieldsAndInvalidNestedValuesAreRejected() {
        val data=payload(); val id=data.getValue("analysisId") as String; val e=AnalysisDocumentCodec.encode(data,id)
        check(AnalysisDocumentCodec.decode(e.header+("rawPose" to listOf(0,1)),e.parts,id)==null)
        val hip=e.parts.getValue("HIP")
        check(AnalysisDocumentCodec.decode(e.header,e.parts+("HIP" to (hip+("rawPose" to listOf(0,1)))),id)==null)
        val joints=hip.getValue("joints") as Map<*,*>; val left=joints["LEFT_HIP"] as Map<*,*>
        val invalid=hip+("joints" to (joints+("LEFT_HIP" to (left+("minimumDegrees" to Double.NaN)))))
        check(AnalysisDocumentCodec.decode(e.header,e.parts+("HIP" to invalid),id)==null)
    }
    @Test fun cannotEncodeInvalidPayload() {
        val data=payload(); val id=data.getValue("analysisId") as String
        check(runCatching { AnalysisDocumentCodec.encode(data+("rawPose" to listOf(0,1)),id) }.isFailure)
    }
}
