package com.deadshot.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.deadshot.ai.core.skills.ProfessionalSkillProfile
import com.deadshot.ai.core.skills.ProfessionalSkillRuntimeAuditor
import com.deadshot.ai.core.skills.SkillRegistry

private val CapabilityPanel = Color(0xFF111B2B)
private val CapabilityMuted = Color(0xFF9EADC3)
private val CapabilityText = Color(0xFFE7EDF7)

@Composable
fun SpecialistReadinessScreen(
    profiles: List<ProfessionalSkillProfile>,
    registry: SkillRegistry,
    onBack: () -> Unit
) {
    val audits = ProfessionalSkillRuntimeAuditor.inspect(profiles, registry)
    val productionReady = ProfessionalSkillRuntimeAuditor.productionReadyCount(audits)
    Column(
        Modifier.fillMaxSize().background(Color(0xFF070D18))
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text("SPECIALIST & CREATOR READINESS", color = CapabilityText, fontSize = 17.sp)
        Text("${productionReady} / ${audits.size} profiles verified on the target device",
            color = if (productionReady == audits.size && audits.isNotEmpty()) Color(0xFF70D6A1) else Color(0xFFFFC56A),
            fontSize = 12.sp)
        Text(
            "This audit compares catalog profiles with actual runtime registrations. A registered skill, planning adapter, passing unit test or generated report is not target-device production acceptance.",
            color = CapabilityMuted, fontSize = 10.sp
        )
        audits.forEach { audit ->
            Card(colors = CardDefaults.cardColors(containerColor = CapabilityPanel)) {
                Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(audit.displayName, color = CapabilityText, fontSize = 12.sp)
                    Text(audit.declaredReadiness.name, color = CapabilityMuted, fontSize = 10.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (audit.adapterRegisteredByProfileId) "Exact-ID adapter: registered" else "Exact-ID adapter: not registered", color = CapabilityMuted, fontSize = 9.sp)
                        Text(if (audit.verifiedOnTargetDevice) "DEVICE VERIFIED" else "NOT DEVICE VERIFIED", color = CapabilityMuted, fontSize = 9.sp)
                    }
                    audit.adapterExecutionReadiness?.let {
                        Text(it, color = CapabilityMuted, fontSize = 9.sp)
                    }
                    Text(
                        "Required engines: ${audit.requiredEngineCount} · Quality gates: ${audit.requiredQualityGateCount}",
                        color = CapabilityMuted, fontSize = 9.sp
                    )
                }
            }
        }
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("BACK TO SETTINGS") }
    }
}
