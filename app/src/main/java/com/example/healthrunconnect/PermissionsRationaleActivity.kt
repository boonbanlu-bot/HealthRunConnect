package com.example.healthrunconnect

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** หน้าอธิบายการใช้ข้อมูลสุขภาพ ที่ Health Connect จะเปิดเมื่อผู้ใช้กดดูรายละเอียดสิทธิ์ */
class PermissionsRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                Scaffold { padding ->
                    Column(Modifier.padding(padding).padding(24.dp)) {
                        Text("การใช้ข้อมูลสุขภาพ", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "แอปนี้อ่านข้อมูลการออกกำลังกาย ระยะทาง ก้าวเดิน แคลอรี่ อัตราการเต้นของหัวใจ HRV VO₂max " +
                                "การนอนหลับ น้ำหนักและองค์ประกอบร่างกาย ความดัน น้ำตาล ออกซิเจน อุณหภูมิ การดื่มน้ำ และโภชนาการ " +
                                "จาก Health Connect เพื่อแสดงผลบนอุปกรณ์ของคุณ " +
                                "แอปไม่ได้แก้ไขหรือเขียนข้อมูล ข้อมูลจะออกจากแอปเฉพาะเมื่อคุณกดส่งไป ChatGPT " +
                                "หรือแอปอื่นที่คุณเลือก " +
                                "คุณสามารถเพิกถอนสิทธิ์ได้ทุกเมื่อในการตั้งค่า Health Connect",
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}
