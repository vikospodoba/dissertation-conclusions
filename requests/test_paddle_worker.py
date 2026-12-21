import unittest
from paddle_worker import reading_rows


def fragment(text, x, y, width=100, height=20):
    return {"text": text, "polygon": [[x, y], [x + width, y], [x + width, y + height], [x, y + height]]}


class ReadingRowsTest(unittest.TestCase):
    def test_orders_fragments_by_geometry_instead_of_detector_sequence(self):
        lines = [fragment("Сергеевич", 300, 99), fragment("Евгений", 150, 102),
                 fragment("Тюренков", 0, 100), fragment("профессор", 0, 140)]
        self.assertEqual(reading_rows(lines), "Тюренков Евгений Сергеевич\nпрофессор\n")

    def test_keeps_distinct_rows_and_does_not_invent_missing_text(self):
        lines = [fragment("", 0, 0), fragment("ФИО", 0, 30), fragment("Должность", 0, 60)]
        self.assertEqual(reading_rows(lines), "ФИО\nДолжность\n")
        self.assertEqual(reading_rows([]), "")


if __name__ == '__main__':
    unittest.main()
