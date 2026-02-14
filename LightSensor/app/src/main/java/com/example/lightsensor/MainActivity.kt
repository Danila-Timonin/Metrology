package com.example.lightsensor

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.formatter.ValueFormatter
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : AppCompatActivity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var magneticSensor: Sensor? = null
    private val measurements = mutableListOf<Int>()

    // UI элементы
    private lateinit var chart: BarChart
    private lateinit var currentSensorValueTextView: TextView  // отдельный TextView
    private lateinit var meanTextView: TextView
    private lateinit var stdDevTextView: TextView
    private lateinit var nEditText: EditText
    private lateinit var tEditText: EditText
    private lateinit var startButton: Button
    private lateinit var progressCard: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var progressTextView: TextView
    private lateinit var countTextView: TextView

    private val scope = MainScope()
    private var measurementJob: Job? = null
    private var lastMagneticFieldValue: Int = 0
    private var isSensorDataAvailable = false

    // Для отображения компонент по осям
    private var lastX: Float = 0f
    private var lastY: Float = 0f
    private var lastZ: Float = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        initViews()
        initSensor()
    }

    private fun initViews() {
        chart = findViewById(R.id.chart)
        currentSensorValueTextView = findViewById(R.id.currentSensorValueTextView)  // Инициализация нового TextView
        meanTextView = findViewById(R.id.meanTextView)
        stdDevTextView = findViewById(R.id.stdDevTextView)
        nEditText = findViewById(R.id.nEditText)
        tEditText = findViewById(R.id.tEditText)
        startButton = findViewById(R.id.startButton)
        progressCard = findViewById(R.id.progressCard)
        progressBar = findViewById(R.id.progressBar)
        progressTextView = findViewById(R.id.progressTextView)
        countTextView = findViewById(R.id.countTextView)

        // Устанавливаем значения по умолчанию
        nEditText.setText("10")
        tEditText.setText("500")

        startButton.setOnClickListener {
            startMeasurementSeries()
        }
    }

    private fun initSensor() {
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        magneticSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        if (magneticSensor == null) {
            currentSensorValueTextView.text = "Магнитометр НЕ НАЙДЕН"
            startButton.isEnabled = false
        } else {
            currentSensorValueTextView.text = "Ожидание данных от магнитометра..."
        }
    }

    override fun onResume() {
        super.onResume()
        magneticSensor?.also { sensor ->
            sensorManager.registerListener(
                this,
                sensor,
                SensorManager.SENSOR_DELAY_NORMAL
            )
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) {
            lastX = event.values[0]
            lastY = event.values[1]
            lastZ = event.values[2]

            val magnitude = sqrt(lastX * lastX + lastY * lastY + lastZ * lastZ)
            lastMagneticFieldValue = magnitude.roundToInt()

            if (!isSensorDataAvailable) {
                isSensorDataAvailable = true
                runOnUiThread {
                    startButton.isEnabled = true
                }
            }

            runOnUiThread {
                currentSensorValueTextView.text = """
                    X: ${"%.1f".format(lastX)} мкТл
                    Y: ${"%.1f".format(lastY)} мкТл
                    Z: ${"%.1f".format(lastZ)} мкТл
                    Модуль: $lastMagneticFieldValue мкТл
                """.trimIndent()
            }
        }
    }

    private fun startMeasurementSeries() {
        val n = nEditText.text.toString().toIntOrNull()
        val t = tEditText.text.toString().toLongOrNull()

        if (n == null || t == null || n <= 0 || t <= 0) {
            Toast.makeText(this, "Введите положительные числа N и T", Toast.LENGTH_SHORT).show()
            return
        }

        if (!isSensorDataAvailable) {
            Toast.makeText(this, "Данные от датчика ещё не получены. Подождите...", Toast.LENGTH_SHORT).show()
            return
        }

        // Отменяем предыдущую серию
        measurementJob?.cancel()
        measurements.clear()
        chart.clear()

        // Очищаем статистику
        meanTextView.text = "--- мкТл"
        stdDevTextView.text = "--- мкТл"
        countTextView.text = "0"

        Toast.makeText(this, "Начало измерений: N=$n, T=$t мсек", Toast.LENGTH_SHORT).show()

        measurementJob = scope.launch {
            // Показываем прогресс
            withContext(Dispatchers.Main) {
                progressCard.visibility = View.VISIBLE
                progressBar.max = n
                startButton.isEnabled = false
            }

            var measurementCount = 0
            while (measurementCount < n) {
                delay(t)

                val currentValue = lastMagneticFieldValue
                measurements.add(currentValue)

                // Обновляем прогресс
                withContext(Dispatchers.Main) {
                    progressBar.progress = measurementCount + 1
                    progressTextView.text = "Измерение ${measurementCount + 1}/$n: $currentValue мкТл"
                    countTextView.text = "${measurements.size}"
                }

                measurementCount++
            }

            // Завершение
            withContext(Dispatchers.Main) {
                progressCard.visibility = View.GONE
                startButton.isEnabled = true
                finishMeasurements()
            }
        }
    }

    private fun finishMeasurements() {
        if (measurements.isEmpty()) {
            Toast.makeText(this, "Нет данных для анализа", Toast.LENGTH_SHORT).show()
            return
        }

        val mean = calculateMean(measurements)
        val stdDev = calculateStandardDeviation(measurements)

        meanTextView.text = "${"%.1f".format(mean)} мкТл"
        stdDevTextView.text = "${"%.2f".format(stdDev)} мкТл"

        updateChart(measurements)

        Toast.makeText(this, "Измерения завершены! N = ${measurements.size}", Toast.LENGTH_SHORT).show()
    }

    private fun calculateMean(data: List<Int>): Float {
        return data.average().toFloat()
    }

    private fun calculateStandardDeviation(data: List<Int>): Float {
        val mean = calculateMean(data)
        val variance = data.map { (it - mean) * (it - mean) }.average().toFloat()
        return sqrt(variance)
    }

    private fun updateChart(data: List<Int>) {
        // Считаем частоту каждого значения (количество вхождений)
        val frequencyMap = data.groupingBy { it }.eachCount()

        // Используем абсолютную частоту (frequency), а не относительную (frequency/n)
        val entries = frequencyMap.map { (value, frequency) ->
            BarEntry(value.toFloat(), frequency.toFloat())  // ← Убрали деление на n
        }

        val dataSet = BarDataSet(entries, "Распределение модуля магнитного поля (мкТл)")
        dataSet.color = android.graphics.Color.rgb(66, 133, 244)
        dataSet.valueTextColor = android.graphics.Color.WHITE
        dataSet.setDrawValues(false)

        val barData = BarData(dataSet)
        chart.data = barData

        // Настройка осей
        val xAxis = chart.xAxis
        xAxis.valueFormatter = IntAxisValueFormatter()
        xAxis.granularity = 1f
        xAxis.textColor = android.graphics.Color.WHITE
        xAxis.axisLineColor = android.graphics.Color.WHITE
        xAxis.labelCount = 10

        val yAxis = chart.axisLeft
        yAxis.granularity = 1f  // Теперь шаг 1 (было 0.05f)
        yAxis.textColor = android.graphics.Color.WHITE
        yAxis.axisLineColor = android.graphics.Color.WHITE
        yAxis.axisMinimum = 0f
        // Убираем процентный форматтер
        yAxis.valueFormatter = object : ValueFormatter() {
            override fun getFormattedValue(value: Float): String {
                return value.toInt().toString()  // Просто целое число
            }
        }

        chart.axisRight.isEnabled = false
        chart.description.isEnabled = false
        chart.legend.textColor = android.graphics.Color.WHITE
        chart.setBackgroundColor(android.graphics.Color.DKGRAY)
        chart.invalidate()
    }

    override fun onDestroy() {
        super.onDestroy()
        measurementJob?.cancel()
        scope.cancel()
    }

    inner class IntAxisValueFormatter : ValueFormatter() {
        override fun getFormattedValue(value: Float): String {
            return value.toInt().toString()
        }
    }
}