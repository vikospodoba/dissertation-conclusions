"""Create a review template, not an approved council form. Run with python-docx installed."""
import argparse
from pathlib import Path
from docx import Document
from docx.shared import Cm, Pt
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn


def build(path: Path):
    doc = Document()
    section = doc.sections[0]
    section.page_width, section.page_height = Cm(21), Cm(29.7)
    section.top_margin, section.bottom_margin = Cm(2), Cm(2)
    section.left_margin, section.right_margin = Cm(3), Cm(1.5)
    for name in ['Normal', 'Title', 'Heading 1', 'Heading 2']:
        style = doc.styles[name]
        style.font.name = 'Times New Roman'
        style.font.size = Pt(14)
        style.font.color.rgb = __import__('docx').shared.RGBColor(0, 0, 0)
        style.paragraph_format.line_spacing = 1.15
        style.paragraph_format.space_after = Pt(6)
        style.paragraph_format.keep_together = False
        style.paragraph_format.widow_control = True
    doc.styles['Normal'].paragraph_format.first_line_indent = Cm(1.25)
    for name in ['Title', 'Heading 1', 'Heading 2']:
        doc.styles[name].font.bold = True
        doc.styles[name].paragraph_format.first_line_indent = Cm(0)
        doc.styles[name].paragraph_format.keep_with_next = True
    title = doc.add_paragraph('ПРОЕКТ ЗАКЛЮЧЕНИЯ\nДИССЕРТАЦИОННОГО СОВЕТА {{fact.council}}', 'Title')
    title.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p = doc.add_paragraph('Рабочая форма для проверки по структуре опубликованного заключения совета. '
                          'Не утверждена заказчиком. Незаполненные сведения и результаты генерации требуют сверки.')
    p.paragraph_format.first_line_indent = Cm(0)
    p.runs[0].font.size = Pt(11)
    doc.add_heading('Сведения о защите', 1)
    for text in [
        'Соискатель: {{fact.identity.applicant}}.',
        'Тема диссертации: «{{fact.identity.title}}».',
        'Искомая степень: {{fact.identity.degree}}. Научная специальность: {{fact.identity.specialty}}.',
        'Дата защиты: {{fact.defenseDate}}.',
        'Место выполнения работы: {{fact.workplace}}.',
        'Научный руководитель или консультант: {{fact.supervisor}}.',
    ]:
        doc.add_paragraph(text)
    for key, title in [
        ('opponents', 'Оппоненты и ведущая организация'),
        ('reviews', 'Обзор отзывов и замечаний'),
    ]:
        doc.add_heading(title, 1)
        doc.add_paragraph('{{section.' + key + '}}')
    doc.add_heading('Публикации по теме диссертации', 1)
    doc.add_paragraph('{{publications}}')
    for key, title in [
        ('novelty', 'Научная новизна'),
        ('theoreticalSignificance', 'Теоретическая значимость'),
        ('practicalSignificance', 'Практическая значимость'),
        ('reliability', 'Достоверность результатов'),
        ('personalContribution', 'Личный вклад соискателя'),
    ]:
        doc.add_heading(title, 1)
        doc.add_paragraph('{{section.' + key + '}}')
    doc.add_heading('Сведения, вносимые на заседании', 1)
    doc.add_paragraph('Состав совета: {{meeting.total}}. Присутствовали: {{meeting.present}}. '
                      'Тайное голосование: за — {{meeting.for}}, против — {{meeting.against}}, '
                      'недействительных бюллетеней — {{meeting.invalid}}.')
    doc.add_heading('Критические замечания в ходе защиты', 2)
    doc.add_paragraph('{{meeting.remarks}}')
    doc.add_heading('Ответы соискателя', 2)
    doc.add_paragraph('{{meeting.responses}}')
    doc.add_heading('Вывод и решение совета', 1)
    doc.add_paragraph('{{section.evaluation}}')
    p = section.footer.paragraphs[0]
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    field = OxmlElement('w:fldSimple')
    field.set(qn('w:instr'), 'PAGE')
    p._p.append(field)
    doc.core_properties.title = 'Рабочий шаблон проекта заключения диссертационного совета'
    doc.core_properties.subject = 'Для технической проверки; требуется утверждение заказчиком'
    doc.core_properties.author = 'Codex — техническая подготовка'
    path.parent.mkdir(parents=True, exist_ok=True)
    doc.save(path)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    build(parser.parse_args().output)
