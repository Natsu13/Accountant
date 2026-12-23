// Sdílená logika z Kotlinu (modul :shared, cíl js) — stejný kód jako v aplikaci.
// Sestavení: ./gradlew :shared:jsBrowserProductionLibraryDistribution
import { Shared, JsCalcContext, JsScenario, JsValue, WebModel, InvoiceTools } from 'accountant-shared'

export const K = Shared.getInstance()
export { JsCalcContext, JsScenario, JsValue, WebModel }
export const IT = InvoiceTools.getInstance()
export type { JsOcc, JsBudget, JsGoal, JsDay, JsForecast, JsEvent, JsRefOption, JsFlow, JsPricePoint, JsProduct, JsShopPrice, JsRecurring } from 'accountant-shared'
