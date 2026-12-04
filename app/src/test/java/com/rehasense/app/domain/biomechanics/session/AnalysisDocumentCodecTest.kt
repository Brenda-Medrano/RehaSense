package com.rehasense.app.domain.biomechanics.session

import com.rehasense.app.data.biomechanics.CameraBiomechanicsProcessor
import com.rehasense.app.domain.pose.*
import org.junit.Test
import com.rehasense.app.domain.fusion.*

class AnalysisDocumentCodecTest {
    private fun summary(): BiomechanicalSessionSummary {
        val worker = CameraBiomechanicsProcessor()
        val points = listOf(23 to (.25f to .2f),25 to (.25f to .5f),27 to (.35f to .7f),
            11 to (.25f to .1f),31 to (.4f to .7f),24 to (.65f to .2f),26 to (.65f to .5f),
            28 to (.75f to .7f),12 to (.65f to .1f),32 to (.8f to .7f)).map { (id,xy) ->
            PoseLandmark(BodyLandmark.fromId(id)!!,NormalizedPosition(xy.first,xy.second,null),null,.9f,.9f)
        }
        worker.process(PoseFrame(0,1000,1000,points)); worker.process(PoseFrame(100,1000,1000,points))
        return worker.finishSummary()!!
    }
    private fun payload() = summary().toStorageFields()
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
    private fun metadata(mode: SessionMode = SessionMode.CAMERA_AND_IMU,
        coverage: FusionFrameCoverage = FusionFrameCoverage(visionOnly = 1, complemented = 1),
        usable: Long = 2, peak: Double? = 12.0, speed: Double? = 20.0, reps: Int? = 0) =
        FusionSessionSummary(mode, 200, reps, coverage, 0, usable, peak, speed)
    @Test fun versionTwoRoundTripPreservesIdentityAndVisualMetrics() {
        val original = summary()
        val enriched = checkNotNull(original.withFusion(metadata()))
        val data = enriched.toStorageFields()
        check(enriched.analysisId == original.analysisId && enriched.schemaVersion == 2)
        check(data - "fusion" == original.toStorageFields() + ("schemaVersion" to 2))
        val e = AnalysisDocumentCodec.encode(data, enriched.analysisId)
        check(AnalysisStoragePolicy.samePayload(data, AnalysisDocumentCodec.decode(e.header,e.parts,enriched.analysisId)))
    }
    @Test fun cameraOnlyKeepsUnavailablePeaksNull() {
        val s = summary(); val f = metadata(SessionMode.CAMERA_ONLY, FusionFrameCoverage(visionOnly = 2), 0, null, null)
        val data = checkNotNull(s.withFusion(f)).toStorageFields()
        val fields = data["fusion"] as Map<*, *>
        check(fields["analysisMode"] == "CAMERA_ONLY" && fields["peakAssociatedSegmentSpeedDegreesPerSecond"] == null)
        check(AnalysisStoragePolicy.validPayload(data,s.analysisId))
    }
    @Test fun independentImuAvailabilityDoesNotInventFusion() {
        val s = summary(); val f = metadata(coverage = FusionFrameCoverage(visionOnly = 2), peak = null, speed = null)
        val fields = checkNotNull(s.withFusion(f)).fusion!!.toFields()
        check(fields["usableImuFrames"] == 2L && fields["complementedFrames"] == 0L)
    }
    @Test fun mismatchedOrInvalidMetadataCannotAttach() {
        val s = summary()
        check(s.withFusion(metadata(reps = 1)) == null)
        check(s.withFusion(metadata(coverage = FusionFrameCoverage(visionOnly = 1))) == null)
        check(s.withFusion(metadata(mode = SessionMode.CAMERA_ONLY)) == null)
        check(s.withFusion(metadata(peak = Double.NaN)) == null)
        check(s.withFusion(metadata(usable = 0)) == null)
    }
    @Test fun rejectsUnexpectedFieldsAndSchemaMismatch() {
        val s = summary(); val data = checkNotNull(s.withFusion(metadata())).toStorageFields()
        val f = data["fusion"] as Map<*, *>
        for (bad in listOf(f + ("deviceId" to "x"), f + ("analysisMode" to "CAMERA_ONLY"),
            f + ("usableImuFrames" to 1.0), f + ("peakAssociatedSegmentSpeedDegreesPerSecond" to 1000.0))) {
            check(!AnalysisStoragePolicy.validPayload(data + ("fusion" to bad),s.analysisId))
        }
        check(!AnalysisStoragePolicy.validPayload(data - "fusion",s.analysisId))
        check(!AnalysisStoragePolicy.validPayload(data + ("schemaVersion" to 1),s.analysisId))
    }
}
